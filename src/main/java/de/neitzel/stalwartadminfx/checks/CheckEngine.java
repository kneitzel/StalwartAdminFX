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
    public record Handle(UUID id, CompletionStage<CheckRun> completion) { }

    private final Clock clock;
    private final CheckHistory journal;
    private final Map<UUID, Execution> active = new HashMap<>();
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().factory());
    private boolean closed;

    /**
     * Opens the exclusively owned history from a non-UI thread.
     * @param directory local journal directory for this workspace
     * @param clock source of UTC timestamps for recorded findings
     * @throws IOException if the journal is unreadable or already in use
     */
    public CheckEngine(Path directory, Clock clock) throws IOException {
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
     * @throws IOException if the initial checkpoint cannot be saved
     * @throws IllegalStateException after shutdown
     */
    public synchronized Handle start(CheckPlan plan, CheckPlan.Source source) throws IOException {
        ensureOpen();
        long now = clock.millis();
        var run = new CheckRun(UUID.randomUUID(), plan.profile(), plan.target(), Objects.requireNonNull(source),
                now, Math.addExact(now, plan.timeout().toMillis()), null, Status.RUNNING, List.of());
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
     * @throws IOException if expired results cannot be removed
     */
    public synchronized List<CheckRun> history() throws IOException {
        ensureOpen();
        journal.prune(clock.millis(), null, 0);
        return journal.runs();
    }

    /**
     * Reads the current retention setting.
     * @param profile opaque profile ID
     * @return whole days of completed history to retain
     */
    public synchronized int retentionDays(UUID profile) { return journal.retention(Objects.requireNonNull(profile)); }

    /**
     * Changes the owner's policy and immediately expires its older results.
     * @param profile opaque profile ID
     * @param days retention of 1 to 3650 days
     * @throws IOException if saving the policy or pruning fails
     */
    public synchronized void setRetentionDays(UUID profile, int days) throws IOException {
        ensureOpen();
        if (days < 1 || days > 3650) throw new IllegalArgumentException("Retention must be 1 to 3650 days");
        journal.prune(clock.millis(), Objects.requireNonNull(profile), days);
    }

    /** Guards disk operations after the exclusive journal lock has been released. */
    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Engine closed");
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

    private final class Execution implements Runnable {
        private CheckRun run;
        private final CheckPlan plan;
        private final CompletableFuture<CheckRun> done = new CompletableFuture<>();
        private final Thread worker;
        private ScheduledFuture<?> timeout;
        private Status stopped;
        private boolean measuring;

        /** Called with the engine monitor held. Only probe work is interrupted, never a journal write. */
        private boolean stop(Status reason) {
            if (stopped != null || run.ended() != null) return false;
            stopped = reason;
            if (measuring) worker.interrupt();
            return true;
        }

        /** Resolves cancellation and an elapsed deadline even if the timer has not yet received CPU time. */
        private Status outcome(Status measured) {
            if (stopped != null) return stopped;
            return clock.millis() >= run.deadline() ? Status.TIMED_OUT : measured;
        }

        /** Prepares a worker for one durably recorded run. */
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
                    try {
                        finding = switch (step.probe().measure(Instant.ofEpochMilli(run.deadline()))) {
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
                        run = run.record(finding, clock.millis(), finding != Status.SUCCESS || index == plan.steps().size() - 1);
                        journal.save(run);
                        if (run.ended() != null) break;
                    }
                }
            } catch (Throwable failure) {
                problem = failure;
            } finally {
                synchronized (CheckEngine.this) {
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
     * @throws IOException if the journal cannot be closed
     */
    @Override public void close() throws IOException {
        List<Thread> workers;
        synchronized (this) {
            closed = true;
            active.values().forEach(execution -> execution.stop(Status.CANCELED));
            timer.shutdownNow();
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
            journal.close();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
