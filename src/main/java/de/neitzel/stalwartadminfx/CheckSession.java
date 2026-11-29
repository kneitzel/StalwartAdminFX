package de.neitzel.stalwartadminfx;

import de.neitzel.stalwartadminfx.checks.CheckEngine;
import de.neitzel.stalwartadminfx.checks.CheckPlan;
import de.neitzel.stalwartadminfx.checks.CheckRun;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns the local profile and serializes journal commands away from the JavaFX thread. */
final class CheckSession {
    static final UUID LOCAL = UUID.fromString("c53348c4-1d3d-487d-b764-fa09b30f80e2");
    /** Immutable view of the saved runs and current local-profile retention. */
    record History(List<CheckRun> runs, int days) { }

    private final Path workspace;
    private final Path directory;
    private final ExecutorService commands = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private CheckEngine engine;
    private CompletionStage<Void> closing;

    /** Opens the local diagnostic service lazily when a journal or a command requires it. */
    CheckSession(Path workspace) {
        this.workspace = workspace;
        directory = workspace.resolve("checks");
    }

    /** Initializes an exclusively owned journal on the command thread. */
    private CheckEngine engine() throws IOException {
        if (engine == null) engine = new CheckEngine(directory, Clock.systemUTC());
        return engine;
    }

    /** Reads retained runs and preferences without creating a journal for an unused workspace. */
    CompletionStage<History> read() {
        return submit(() -> {
            if (engine == null && Files.notExists(directory.resolve("history.json"))) return new History(List.of(), 30);
            var active = engine();
            return new History(active.history(), active.retentionDays(LOCAL));
        });
    }

    /** Manually checks readability and a disposable UTF-8 round trip in the configured workspace. */
    CompletionStage<CheckEngine.Handle> start() {
        return submit(() -> {
            var read = new CheckPlan.Step("store-read", CheckPlan.Point.DESKTOP, deadline ->
                    Files.isReadable(workspace) ? CheckPlan.Finding.SUCCESS : CheckPlan.Finding.FAILED);
            var write = new CheckPlan.Step("store-write", CheckPlan.Point.DESKTOP, deadline -> {
                Path probe = Files.createTempFile(workspace, "check-", ".tmp");
                try {
                    Files.writeString(probe, "StalwartAdminFX");
                    return Files.readString(probe).equals("StalwartAdminFX")
                            ? CheckPlan.Finding.SUCCESS : CheckPlan.Finding.FAILED;
                } finally { Files.deleteIfExists(probe); }
            });
            var plan = new CheckPlan(LOCAL, "workspace", Duration.ofSeconds(10), List.of(read, write));
            return engine().start(plan, CheckPlan.Source.MANUAL);
        });
    }

    /** Requests interruption of the run selected in the tool window. */
    CompletionStage<Boolean> cancel(UUID id) { return submit(() -> engine().cancel(id)); }

    /** Persists the local profile's retention policy and applies it to existing results. */
    CompletionStage<Void> retain(int days) {
        return submit(() -> {
            engine().setRetentionDays(LOCAL, days);
            return null;
        });
    }

    /** Queues a command and reports both I/O and unexpected failures to its caller. */
    private synchronized <T> CompletionStage<T> submit(Callable<T> command) {
        if (closing != null) return CompletableFuture.failedFuture(new IllegalStateException("Check session closed"));
        var result = new CompletableFuture<T>();
        commands.execute(() -> {
            try { result.complete(command.call()); }
            catch (Exception failure) { result.completeExceptionally(failure); }
        });
        return result;
    }

    /** Cancels measurements and releases the history before another workspace can reopen it. */
    synchronized CompletionStage<Void> close() {
        if (closing == null) {
            closing = submit(() -> {
                if (engine != null) engine.close();
                return null;
            });
            commands.shutdown();
        }
        return closing;
    }
}
