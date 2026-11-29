package de.neitzel.stalwartadminfx;

import de.neitzel.stalwartadminfx.checks.*;

import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/**
 * Single scheduler process for a workspace. Each cadence slot is reserved durably before dispatch.
 */
final class ScheduledRunner implements AutoCloseable {
    /** Authoritative checkpoint location. */
    private final Path file;

    /** Validated point and schedule settings. */
    private final RunnerConfig config;

    /** Wall clock for public timestamps. */
    private final Clock clock;

    /** Protocol and mail implementations bound to this workspace. */
    private final RunnerTargets targets;

    /** Exclusive owner of the runner journal and active probes. */
    private final CheckEngine engine;

    /** Independent alert transport and textfile exporter. */
    private final RunnerExport export;

    /** Executor isolating network delivery from the scheduler heartbeat. */
    private final ExecutorService notifications =
            Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());

    /** In-process completions keyed by profile until terminal reconciliation. */
    private final Map<UUID, CheckEngine.Handle> active = new HashMap<>();

    /** Durable scheduling and alert state. */
    private RunnerLedger ledger;

    /** Latest successfully committed bytes, used to avoid rewriting an unchanged cursor. */
    private String committed;

    /** Current webhook attempt, or null between deliveries. */
    private Future<Boolean> posting;

    /** Stable event ID associated with the current HTTP attempt. */
    private UUID pending;

    /** Earliest permissible retry time after an unavailable receiver. */
    private long retryAfter;

    /** Whether the service has begun releasing its owned resources. */
    private boolean closed;

    /**
     * Opens the configured service with credentials from this process.
     *
     * @param directory workspace
     * @param clock source of timestamps
     * @return exclusively owned runner
     * @throws IOException if already running or configuration cannot be loaded
     */
    static ScheduledRunner open(Path directory, Clock clock) throws IOException {
        return new ScheduledRunner(directory, clock, System::getenv);
    }

    /**
     * Opens a runner with a runtime environment seam for independent notification delivery.
     *
     * @param workspace workspace containing the catalogs and runner.json
     * @param clock UTC clock
     * @param secrets environment or test lookup for the webhook endpoint and bearer token
     * @throws IOException for an unavailable lock, invalid configuration or failed recovery
     */
    ScheduledRunner(Path workspace, Clock clock, Function<String, String> secrets)
            throws IOException {
        this.clock = clock;
        config = RunnerConfig.load(workspace);
        targets = new RunnerTargets(workspace, config);
        file = workspace.resolve("runner/state.json");
        engine = new CheckEngine(workspace.resolve("runner/checks"), clock, config.point());
        try {
            ledger = RunnerLedger.load(file, config.point());
            ledger.slots
                    .keySet()
                    .retainAll(
                            config.schedules().stream()
                                    .map(RunnerConfig.Schedule::profile)
                                    .toList());
            for (var s : config.schedules())
                engine.setRetentionDays(s.profile(), s.retentionDays());
            export = new RunnerExport(workspace, config, secrets);
        } catch (IOException | RuntimeException ex) {
            engine.close();
            throw ex;
        }
    }

    /**
     * Runs one scheduling pass, dispatching newly due targets and processing durable completions.
     *
     * @throws IOException if the next scheduling decision or a checkpoint cannot be persisted
     */
    synchronized void tick() throws IOException {
        if (closed) throw new IllegalStateException("Runner closed");
        long now = clock.millis();
        if (ledger.heartbeat != 0 && now - ledger.heartbeat > config.staleSeconds() * 1000L)
            ledger.event("RUNNER_GAP", null, now);
        if (ledger.heartbeat == 0
                || now < ledger.heartbeat
                || now - ledger.heartbeat >= config.heartbeatSeconds() * 1000L)
            ledger.heartbeat = now;
        var runs = engine.history();
        for (var s : config.schedules()) {
            var slot = ledger.slots.computeIfAbsent(s.profile(), k -> new RunnerLedger.Slot());
            boolean maintenance =
                    s.maintenance().stream().anyMatch(w -> w.contains(clock.instant()));
            if (maintenance != slot.maintenance) {
                slot.maintenance = maintenance;
                if (maintenance) slot.failures = 0;
                ledger.event(maintenance ? "MAINTENANCE" : "MAINTENANCE_END", s.profile(), now);
            }
            finish(s, slot, runs, now);
            if (slot.claimedAt != null || now < slot.nextAt) continue;
            slot.nextAt = now + s.intervalSeconds() * 1000L;
            if (maintenance) continue;
            slot.claimedAt = now;
            save();
            var handle = targets.start(engine, s.profile());
            slot.run = handle.id();
            active.put(s.profile(), handle);
            save();
        }
        flush(now);
    }

    /**
     * Collects completed probes without starting another interval.
     *
     * @throws IOException when the journal or progress file cannot be read or updated
     */
    synchronized void collect() throws IOException {
        var runs = engine.history();
        long now = clock.millis();
        if (ledger.heartbeat == 0
                || now < ledger.heartbeat
                || now - ledger.heartbeat >= config.heartbeatSeconds() * 1000L)
            ledger.heartbeat = now;
        for (var schedule : config.schedules()) {
            var slot = ledger.slots.get(schedule.profile());
            if (slot != null) finish(schedule, slot, runs, now);
        }
        flush(now);
    }

    /**
     * Reconciles the preceding pre-dispatch claim with its terminal journal entry after runtime or
     * restart.
     *
     * @param s schedule
     * @param slot persistent cursor
     * @param runs newest-first committed run history
     * @param now current time
     */
    private void finish(
            RunnerConfig.Schedule s, RunnerLedger.Slot slot, List<CheckRun> runs, long now) {
        if (slot.claimedAt == null) return;
        var handle = active.get(s.profile());
        if (handle != null && !handle.completion().toCompletableFuture().isDone()) return;
        var run =
                runs.stream()
                        .filter(
                                r ->
                                        s.profile().equals(r.profile())
                                                && (slot.run != null
                                                        ? r.id().equals(slot.run)
                                                        : r.started() >= slot.claimedAt)
                                                && config.point().equals(r.measurementId()))
                        .findFirst()
                        .orElse(null);
        if (run != null && run.status() == CheckRun.Status.RUNNING) return;
        active.remove(s.profile());
        slot.claimedAt = null;
        slot.run = null;
        var status = run == null ? CheckRun.Status.NO_MEASUREMENT : run.status();
        slot.result = status.name();
        long ended = run != null && run.ended() != null ? run.ended() : now;
        if (s.maintenance().stream().anyMatch(w -> w.contains(Instant.ofEpochMilli(ended)))) return;
        switch (status) {
            case SUCCESS -> {
                slot.failures = 0;
                if (slot.alarm) {
                    slot.alarm = false;
                    ledger.event("RECOVERY", s.profile(), now);
                }
            }
            case FAILED, TIMED_OUT, NO_MEASUREMENT -> {
                slot.failures = Math.min(s.failures(), slot.failures + 1);
                if (slot.failures >= s.failures() && !slot.alarm) {
                    slot.alarm = true;
                    ledger.event("ALARM", s.profile(), now);
                }
            }
            default -> slot.failures = 0;
        }
    }

    /**
     * Persists export acknowledgements, expires old transitions and publishes monitoring snapshots.
     *
     * @param now current UTC epoch milliseconds
     * @throws IOException on failed durable state or textfile publication
     */
    private void flush(long now) throws IOException {
        if (posting != null && posting.isDone()) {
            boolean delivered = false;
            try {
                delivered = posting.get();
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException ignored) {
            }
            if (delivered) {
                for (var e : ledger.events) if (e.id.equals(pending)) e.exported = true;
            } else retryAfter = now + 30000;
            posting = null;
            pending = null;
        }
        var retention = new HashMap<UUID, Integer>();
        for (var s : config.schedules()) retention.put(s.profile(), s.retentionDays());
        ledger.events.removeIf(
                e ->
                        now - e.at
                                > Duration.ofDays(retention.getOrDefault(e.profile, 30))
                                        .toMillis());
        save();
        if (config.webhookUrlEnvironment() != null && posting == null && now >= retryAfter) {
            var event = ledger.events.stream().filter(e -> !e.exported).findFirst().orElse(null);
            if (event != null) {
                pending = event.id;
                posting = notifications.submit(() -> export.send(config.point(), event));
            }
        }
        export.metrics(ledger);
    }

    /**
     * Commits the schedule cursor before dispatch and after observation or notification changes.
     *
     * @throws IOException if the scheduler cannot atomically checkpoint the next decision
     */
    private void save() throws IOException {
        var state = ledger.json();
        if (!state.equals(committed)) {
            RunnerLedger.publish(file, state, false);
            committed = state;
        }
    }

    /**
     * Finishes a single externally scheduled pass while publishing fresh heartbeats during
     * long-running probes.
     *
     * @throws IOException if publishing or reading the journal fails
     * @throws InterruptedException if shutdown interrupts the waiting caller
     */
    void drain() throws IOException, InterruptedException {
        do {
            collect();
            if (active.isEmpty() && posting == null) return;
            Thread.sleep(250);
        } while (!Thread.currentThread().isInterrupted());
        throw new InterruptedException();
    }

    /**
     * Computes liveness independently from the runner without acquiring its lock.
     *
     * @param workspace workspace containing the configuration and heartbeat
     * @param clock external observer clock
     * @return 0 for a fresh heartbeat and 2 when absent, stale or in the future
     * @throws IOException if configuration or state is corrupt
     */
    static int status(Path workspace, Clock clock) throws IOException {
        var config = RunnerConfig.load(workspace);
        var state = RunnerLedger.load(workspace.resolve("runner/state.json"), config.point());
        long age = clock.millis() - state.heartbeat;
        return state.heartbeat > 0 && age >= 0 && age <= config.staleSeconds() * 1000L ? 0 : 2;
    }

    /**
     * Cancels ongoing checks and releases the journal lock without resending interrupted mail.
     *
     * @throws IOException if the journal cannot be finalized
     */
    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        notifications.shutdownNow();
        export.close();
        engine.close();
    }
}
