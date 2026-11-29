package de.neitzel.stalwartadminfx.checks;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static de.neitzel.stalwartadminfx.checks.CheckPlan.*;
import static de.neitzel.stalwartadminfx.checks.CheckRun.Status.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises check isolation, resource cleanup and persistence of terminal run outcomes. */
class CheckEngineTest {
    /** Creates the fixture for one check history test. */
    CheckEngineTest() {}

    /**
     * Persists stage summaries and missing measurements while keeping private probe data out of history.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the engine, history store or asynchronous run fails
     */
    @Test
    void recordsSuccessfulStageAndMissingMeasurementWithoutPersistingProbeData(@TempDir Path dir) throws Exception {
        UUID profile = UUID.randomUUID();
        try (var engine = new CheckEngine(dir, Clock.systemUTC())) {
            var plan = new CheckPlan(profile, "local-store", Duration.ofSeconds(15), List.of(
                    new Step("read", Point.DESKTOP, deadline -> Finding.SUCCESS),
                    new Step("measure", Point.RUNNER, deadline -> Finding.NO_MEASUREMENT)));
            var result = engine.start(plan, Source.MANUAL).completion().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(NO_MEASUREMENT, result.status());
            assertEquals("read", result.lastSuccess().orElseThrow().name());
            assertEquals(Point.DESKTOP, result.lastSuccess().orElseThrow().point());
            assertEquals(List.of(SUCCESS, NO_MEASUREMENT), result.steps().stream().map(CheckRun.Phase::status).toList());
            var failure = new CheckPlan(profile, "local-store", Duration.ofSeconds(15), List.of(
                    new Step("read", Point.DESKTOP, deadline -> { throw new IllegalStateException("Bearer supersecret mail body"); })));
            assertEquals(FAILED, engine.start(failure, Source.MANUAL).completion().toCompletableFuture().get().status());
        }
        assertFalse(Files.readString(dir.resolve("history.json")).contains("supersecret"));
        try (var reopened = new CheckEngine(dir, Clock.systemUTC())) {
            assertEquals(2, reopened.history().size());
        }
    }

    /**
     * Cancels one profile and expires another, checking independent outcomes and cleanup.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the engine, history store or asynchronous run fails
     */
    @Test
    void simultaneousProfilesCancelOrExpireIndependentlyAndReleaseProbeResources(@TempDir Path dir) throws Exception {
        try (var engine = new CheckEngine(dir, Clock.systemUTC())) {
            var entered = new CountDownLatch(2);
            var released = new CountDownLatch(2);
            Probe blocking = deadline -> {
                entered.countDown();
                try { new CountDownLatch(1).await(5, TimeUnit.SECONDS); }
                finally { released.countDown(); }
                return Finding.SUCCESS;
            };
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();
            var steps = List.of(new Step("probe", Point.DESKTOP, blocking));
            var cancel = engine.start(new CheckPlan(first, "first", Duration.ofSeconds(10), steps), Source.MANUAL);
            var expire = engine.start(new CheckPlan(second, "second", Duration.ofSeconds(1), steps), Source.MANUAL);
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            assertTrue(engine.cancel(cancel.id()));
            assertEquals(CANCELED, cancel.completion().toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertEquals(TIMED_OUT, expire.completion().toCompletableFuture().get(3, TimeUnit.SECONDS).status());
            assertEquals(0, released.getCount());
            var history = engine.history();
            assertTrue(history.stream().anyMatch(run -> run.profile().equals(first) && run.steps().getFirst().status() == CANCELED));
            assertTrue(history.stream().anyMatch(run -> run.profile().equals(second) && run.steps().getFirst().status() == TIMED_OUT));
        }
    }

    /**
     * Recovers the last durable phase and applies the retention limit of each profile.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the engine, history store or asynchronous run fails
     */
    @Test
    void recoversLastDurablePhaseAndHonorsEachProfilesRetention(@TempDir Path dir) throws Exception {
        UUID keep = UUID.randomUUID();
        UUID expire = UUID.randomUUID();
        Clock initial = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        Path beforeCrash = dir.resolve("active");
        Path recovered = Files.createDirectories(dir.resolve("recovered"));
        try (var engine = new CheckEngine(beforeCrash, initial)) {
            engine.setRetentionDays(keep, 5);
            engine.setRetentionDays(expire, 1);
            var success = List.of(new Step("measure", Point.DESKTOP, deadline -> Finding.SUCCESS));
            engine.start(new CheckPlan(expire, "expiring", Duration.ofSeconds(5), success), Source.MANUAL)
                    .completion().toCompletableFuture().get(5, TimeUnit.SECONDS);
            var entered = new CountDownLatch(1);
            var steps = List.of(success.getFirst(), new Step("wait", Point.RUNNER, deadline -> {
                entered.countDown();
                new CountDownLatch(1).await();
                return Finding.SUCCESS;
            }));
            engine.start(new CheckPlan(keep, "durable", Duration.ofSeconds(10), steps), Source.SCHEDULED);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Files.copy(beforeCrash.resolve("history.json"), recovered.resolve("history.json"));
        }
        try (var engine = new CheckEngine(recovered, Clock.offset(initial, Duration.ofDays(2)))) {
            var all = engine.history();
            assertEquals(1, all.size());
            var run = all.getFirst();
            assertEquals(keep, run.profile());
            assertEquals(Source.SCHEDULED, run.source());
            assertEquals(INTERRUPTED, run.status());
            assertEquals(INTERRUPTED, run.steps().getLast().status());
            assertEquals("measure", run.lastSuccess().orElseThrow().name());
            assertEquals(5, engine.retentionDays(keep));
            engine.setRetentionDays(keep, 1);
            assertTrue(engine.history().isEmpty());
        }
    }

    /**
     * Retries a failed terminal persistence operation without rerunning its probe.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the engine, history store or asynchronous run fails
     */
    @Test
    void retriesFailedTerminalWriteWithoutRepeatingTheProbe(@TempDir Path dir) throws Exception {
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        try (var engine = new CheckEngine(dir, Clock.systemUTC())) {
            var step = new Step("measure", Point.DESKTOP, deadline -> {
                attempts.incrementAndGet();
                entered.countDown();
                finish.await(5, TimeUnit.SECONDS);
                return Finding.SUCCESS;
            });
            var handle = engine.start(new CheckPlan(UUID.randomUUID(), "store", Duration.ofSeconds(15), List.of(step)), Source.MANUAL);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Path file = dir.resolve("history.json");
            Path backup = dir.resolve("before.json");
            Files.move(file, backup);
            Files.createDirectory(file);
            finish.countDown();
            assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> handle.completion().toCompletableFuture().get(5, TimeUnit.SECONDS));
            assertThrows(java.io.IOException.class, engine::close);
            Files.delete(file);
            Files.move(backup, file);
            assertEquals(SUCCESS, engine.history().getFirst().status());
        }
        try (var reopened = new CheckEngine(dir, Clock.systemUTC())) {
            var run = reopened.history().getFirst();
            assertEquals(SUCCESS, run.status());
            assertEquals("measure", run.lastSuccess().orElseThrow().name());
            assertEquals(1, attempts.get());
        }
    }
}
