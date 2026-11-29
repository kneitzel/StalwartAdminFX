package de.neitzel.stalwartadminfx.checks;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static de.neitzel.stalwartadminfx.checks.CheckRun.Status;

/** Runs configured probes on independent workers and checkpoints their progress on local storage. */
public final class CheckEngine implements AutoCloseable {
    /**
     * Identifies one execution and provides its terminal checkpoint after resource cleanup.
     * @param id unique run identifier
     * @param completion terminal checkpoint or an exceptional journal failure
     */
    public record Handle(UUID id, CompletionStage<CheckRun> completion) {
        /**
         * Associates a run identifier with its completion notification.
         * @param id unique run identifier
         * @param completion terminal checkpoint or an exceptional journal failure
         * @throws NullPointerException if either argument is null
         */
        public Handle {
            Objects.requireNonNull(id);
            Objects.requireNonNull(completion);
        }
    }

    /** Terminal checkpoints awaiting a successful journal retry. */
    private final Map<UUID, CheckRun> pending = new HashMap<>();
    /** Public identifier of the observation point, or null for the desktop. */
    private final String measurementId;
    /** Time source for persisted checkpoints and deadline comparisons. */
    private final Clock clock;
    /** Exclusive durable store for checkpoints and per-profile retention. */
    private final CheckHistory journal;
    /** Executions that still own a worker or require cleanup, keyed by run ID. */
    private final Map<UUID, Execution> active = new HashMap<>();
    /** Schedules deadline interrupts independently of the probe workers. */
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().factory());
    /** Whether the journal has been released. */
    private boolean closed;
    /** Whether shutdown has begun and new runs must be rejected. */
    private boolean closing;

    /**
     * Opens the exclusively owned history from a non-UI thread.
     * @param directory local journal directory for this workspace
     * @param clock source of UTC timestamps for recorded findings
     * @throws IOException if the journal is unreadable or already in use
     * @throws NullPointerException if the directory or clock is null
     */
    public CheckEngine(Path directory, Clock clock) throws IOException {
        this(directory,clock,null);
    }

    /** Opens a single-writer journal under the named physical or virtual runner point.
     * @param directory local journal directory
     * @param clock UTC clock used for timing
     * @param measurementId public monitoring label, or null for desktop checks
     * @throws IOException if the journal cannot be recovered or is already owned
     * @throws IllegalArgumentException for an invalid measurement point label
     * @throws NullPointerException when clock or directory is absent */
    public CheckEngine(Path directory, Clock clock, String measurementId) throws IOException {
        if (measurementId!=null && !measurementId.matches("[a-z][a-z0-9-]{0,63}")) throw new IllegalArgumentException("Invalid point ID");
        this.measurementId=measurementId;
        this.clock = Objects.requireNonNull(clock);
        journal = new CheckHistory(directory);
        try { journal.recover(clock.millis()); }
        catch (IOException | RuntimeException failure) {
            journal.close();
            throw failure;
        }
        timer.setRemoveOnCancelPolicy(true);
    }

    /**
     * Durably records the start before running any probe.
     * @param plan configured steps and bounded deadline
     * @param source origin of the request
     * @return correlation ID and eventual terminal result
     * @throws IOException if pending or initial checkpoints cannot be saved
     * @throws NullPointerException if plan or source is null
     * @throws ArithmeticException if the absolute deadline overflows epoch milliseconds
     * @throws IllegalStateException after shutdown
     */
    public synchronized Handle start(CheckPlan plan, CheckPlan.Source source) throws IOException {
        ensureOpen();
        flushPending();
        long now = clock.millis();
        var run = new CheckRun(UUID.randomUUID(), plan.profile(), plan.target(), Objects.requireNonNull(source),
                now, Math.addExact(now, plan.timeout().toMillis()), null, Status.RUNNING, List.of(),measurementId);
        journal.save(run);
        var execution = new Execution(run, plan);
        active.put(run.id(), execution);
        execution.timeout = timer.schedule(() -> {
            synchronized (CheckEngine.this) { execution.stop(Status.TIMED_OUT); }
        }, Math.max(0, run.deadline() - clock.millis()), TimeUnit.MILLISECONDS);
        execution.worker.start();
        return new Handle(run.id(), execution.done.minimalCompletionStage());
    }

    /**
     * Reads all retained checkpoints with the most recent starts first.
     * @return immutable history across profiles, including runs in progress
     * @throws IOException if terminal checkpoints or an expiry cannot be saved
     * @throws IllegalStateException while closing or after shutdown
     */
    public synchronized List<CheckRun> history() throws IOException {
        ensureOpen();
        flushPending();
        journal.prune(clock.millis(), null, 0);
        return journal.runs();
    }

    /** Reads committed checkpoints from another process without opening a writer.
     * @param directory dedicated journal directory, including an absent first-run directory
     * @return immutable newest-first history as of the last atomic file replacement
     * @throws IOException if the checkpoint cannot be read or decoded */
    public static List<CheckRun> snapshot(Path directory) throws IOException { return CheckHistory.snapshot(directory); }

    /**
     * Reads the current retention setting.
     * @param profile opaque profile ID
     * @return whole days of completed history to retain
     * @throws NullPointerException if the profile ID is null
     */
    public synchronized int retentionDays(UUID profile) { return journal.retention(Objects.requireNonNull(profile)); }

    /**
     * Changes the owner's policy and immediately expires its older results.
     * @param profile opaque profile ID
     * @param days retention of 1 to 3650 days
     * @throws IOException if saving the policy or pruning fails
     * @throws NullPointerException if the profile ID is null
     * @throws IllegalArgumentException if the day count is outside the supported range
     * @throws IllegalStateException while closing or after shutdown
     */
    public synchronized void setRetentionDays(UUID profile, int days) throws IOException {
        ensureOpen();
        if (days < 1 || days > 3650) throw new IllegalArgumentException("Retention must be 1 to 3650 days");
        flushPending();
        journal.prune(clock.millis(), Objects.requireNonNull(profile), days);
    }

    /**
     * Retries terminal checkpoints reconstructed by a worker after a journal failure.
     * Callers hold the engine monitor so another history read cannot see a stale active phase.
     * @throws IOException if the journal still cannot be replaced
     */
    private void flushPending() throws IOException {
        var entries = pending.values().iterator();
        while (entries.hasNext()) {
            journal.save(entries.next());
            entries.remove();
        }
    }

    /** Guards disk operations after the exclusive journal lock has been released. */
    private void ensureOpen() {
        if (closed || closing) throw new IllegalStateException("Engine closing or closed");
    }

    /**
     * Requests termination of a single run and interrupts its current measurement.
     * @param id run to stop
     * @return true if the request newly canceled an active run
     */
    public synchronized boolean cancel(UUID id) {
        Execution execution = active.get(id);
        return execution != null && execution.stop(Status.CANCELED);
    }

    /** Coordinates one worker, including its deadline and terminal publication. */
    private final class Execution implements Runnable {
        /** Latest checkpoint for this worker's run. */
        private CheckRun run;
        /** Ordered probes and time budget captured when execution starts. */
        private final CheckPlan plan;
        /** Signals the terminal checkpoint after cleanup and publication. */
        private final CompletableFuture<CheckRun> done = new CompletableFuture<>();
        /** Interruptible thread executing this plan's probes. */
        private final Thread worker;
        /** Scheduled stop at the absolute run deadline. */
        private ScheduledFuture<?> timeout;
        /** First requested stop reason, or null while execution may proceed. */
        private Status stopped;
        /** Whether the worker is inside an interruptible measurement. */
        private boolean measuring;

        /**
         * Called with the engine monitor held. Only probe work is interrupted, never a journal write.
         * @param reason administrative stop or deadline outcome
         * @return whether this request stopped the run
         */
        private boolean stop(Status reason) {
            if (stopped != null || run.ended() != null) return false;
            stopped = reason;
            if (measuring) worker.interrupt();
            return true;
        }

        /**
         * Resolves cancellation and an elapsed deadline even if the timer has not yet received CPU time.
         * @param measured result obtained by the worker
         * @return authoritative status at the observation time
         */
        private Status outcome(Status measured) {
            if (stopped != null) return stopped;
            return clock.millis() >= run.deadline() ? Status.TIMED_OUT : measured;
        }

        /**
         * Prepares a worker for one durably recorded run.
         * @param run initial checkpoint
         * @param plan operations to execute
         */
        Execution(CheckRun run, CheckPlan plan) {
            this.run = run;
            this.plan = plan;
            this.worker = Thread.ofVirtual().name("check-" + run.id()).unstarted(this);
        }

        /** Records every stage around the probe and completes the handle after the final journal write. */
        @Override public void run() {
            Throwable problem = null;
            try {
                for (int index = 0; index < plan.steps().size(); index++) {
                    var step = plan.steps().get(index);
                    synchronized (CheckEngine.this) {
                        Status pending = outcome(Status.RUNNING);
                        if (pending != Status.RUNNING) {
                            run = run.record(pending, clock.millis(), true);
                            journal.save(run);
                            break;
                        }
                        run = run.begin(step, clock.millis());
                        journal.save(run);
                        measuring = true;
                    }
                    Status finding;
                    String evidence = "";
                    try {
                        Instant limit = Instant.ofEpochMilli(run.deadline());
                        var observation = step.probe() instanceof CheckPlan.MeasuredProbe detailed
                                ? detailed.observe(limit) : new CheckPlan.Observation(step.probe().measure(limit), "");
                        evidence = observation.evidence();
                        finding = switch (observation.finding()) {
                            case WARNING -> Status.WARNING;
                            case SUCCESS -> Status.SUCCESS;
                            case FAILED -> Status.FAILED;
                            case NO_MEASUREMENT -> Status.NO_MEASUREMENT;
                        };
                    } catch (Exception failed) {
                        finding = Status.FAILED;
                    }
                    synchronized (CheckEngine.this) {
                        measuring = false;
                        Thread.interrupted();
                        finding = outcome(finding);
                        run = run.record(finding, clock.millis(), finding != Status.SUCCESS || index == plan.steps().size() - 1, evidence);
                        journal.save(run);
                        if (run.ended() != null) break;
                    }
                }
            } catch (Throwable failure) {
                problem = failure;
            } finally {
                synchronized (CheckEngine.this) {
                    if (problem != null) {
                        if (run.ended() == null) run = run.record(Status.NO_MEASUREMENT, clock.millis(), true);
                        pending.put(run.id(), run);
                    }
                    timeout.cancel(false);
                    active.remove(run.id());
                }
            }
            if (problem == null) done.complete(run);
            else done.completeExceptionally(problem);
        }
    }

    /**
     * Stops accepting runs, waits for active workers and releases the history lock.
     * @throws IOException if a pending checkpoint cannot be saved or the lock cannot be released; callers may retry
     */
    @Override public void close() throws IOException {
        List<Thread> workers;
        synchronized (this) {
            if (closed) return;
            closing = true;
            active.values().forEach(execution -> execution.stop(Status.CANCELED));
            workers = active.values().stream().map(execution -> execution.worker).toList();
        }
        boolean interrupted = false;
        try {
            for (var worker : workers) {
                while (worker.isAlive()) {
                    try { worker.join(); }
                    catch (InterruptedException pending) { interrupted = true; }
                }
            }
            synchronized (this) {
                if (closed) return;
                try {
                    flushPending();
                    journal.close();
                    closed = true;
                    timer.shutdownNow();
                } finally { closing = false; }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
