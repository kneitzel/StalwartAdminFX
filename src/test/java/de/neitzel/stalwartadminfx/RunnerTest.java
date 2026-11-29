package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;

import de.neitzel.stalwartadminfx.checks.*;
import de.neitzel.stalwartadminfx.checks.protocol.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

class RunnerTest {
    @Test
    void schedulesAcrossRestartsAndSeparatesFailureRecoveryMaintenanceAndOutage(@TempDir Path dir)
            throws Exception {
        int port;
        try (var fixture = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = fixture.getLocalPort();
        }
        UUID profile = UUID.randomUUID();
        var t =
                new ProtocolTarget(
                        profile,
                        "DNS server TCP",
                        "test-target",
                        ProtocolTarget.Method.TCP,
                        "127.0.0.1",
                        port,
                        "",
                        null,
                        "",
                        1,
                        0);
        ProtocolTargets.save(dir, List.of(t));
        var now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var clock = new SetClock(now);
        Files.writeString(
                dir.resolve("runner.json"),
                new Gson()
                        .toJson(
                                Map.of(
                                        "point",
                                        "lab-runner",
                                        "heartbeatSeconds",
                                        2,
                                        "staleSeconds",
                                        6,
                                        "prometheusFile",
                                        dir.resolve("runner.prom").toString(),
                                        "schedules",
                                        List.of(
                                                Map.of(
                                                        "profile",
                                                        profile.toString(),
                                                        "intervalSeconds",
                                                        2,
                                                        "failures",
                                                        2,
                                                        "retentionDays",
                                                        5,
                                                        "maintenance",
                                                        List.of(
                                                                Map.of(
                                                                        "from",
                                                                        now.plusSeconds(8)
                                                                                .toString(),
                                                                        "until",
                                                                        now.plusSeconds(11)
                                                                                .toString())))))));
        try (var r = ScheduledRunner.open(dir, clock)) {
            r.tick();
            r.drain();
            r.tick();
            assertEquals(
                    1,
                    de.neitzel.stalwartadminfx.checks.CheckEngine.snapshot(
                                    dir.resolve("runner/checks"))
                            .size());
            assertFalse(Files.readString(dir.resolve("runner/state.json")).contains("ALARM"));
            assertThrows(java.io.IOException.class, () -> ScheduledRunner.open(dir, clock));
        }
        clock.advance(2);
        try (var r = ScheduledRunner.open(dir, clock)) {
            r.tick();
            r.drain();
            r.tick();
            assertTrue(Files.readString(dir.resolve("runner/state.json")).contains("ALARM"));
            assertEquals(
                    2,
                    de.neitzel.stalwartadminfx.checks.CheckEngine.snapshot(
                                    dir.resolve("runner/checks"))
                            .size());
            assertTrue(
                    de.neitzel.stalwartadminfx.checks.CheckEngine.snapshot(
                                    dir.resolve("runner/checks"))
                            .stream()
                            .allMatch(run -> "lab-runner".equals(run.measurementId())));
            try (var listener = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
                clock.advance(2);
                r.tick();
                r.drain();
                r.tick();
                assertTrue(Files.readString(dir.resolve("runner/state.json")).contains("RECOVERY"));
            }
            clock.advance(4);
            r.tick();
            assertTrue(Files.readString(dir.resolve("runner/state.json")).contains("MAINTENANCE"));
            assertEquals(
                    3,
                    de.neitzel.stalwartadminfx.checks.CheckEngine.snapshot(
                                    dir.resolve("runner/checks"))
                            .size());
        }
        clock.advance(10);
        assertEquals(2, ScheduledRunner.status(dir, clock));
        try (var r = ScheduledRunner.open(dir, clock)) {
            r.tick();
            r.drain();
            r.tick();
            assertTrue(Files.readString(dir.resolve("runner/state.json")).contains("RUNNER_GAP"));
        }
        assertTrue(
                Files.readString(dir.resolve("runner.prom"))
                        .contains("stalwart_admin_runner_heartbeat_seconds"));
        var view = new CheckSession(dir);
        try {
            assertEquals(4, view.read(profile).toCompletableFuture().join().runs().size());
        } finally {
            view.close().toCompletableFuture().join();
        }
    }

    @Test
    void slowProtocolProbeCannotOverlapTheNextCadence(@TempDir Path dir) throws Exception {
        try (var listener = new ServerSocket(0, 4, InetAddress.getLoopbackAddress())) {
            listener.setSoTimeout(4500);
            var profile = UUID.randomUUID();
            ProtocolTargets.save(
                    dir,
                    List.of(
                            new ProtocolTarget(
                                    profile,
                                    "SMTP greeting",
                                    "test-smtp",
                                    ProtocolTarget.Method.SMTP,
                                    "127.0.0.1",
                                    listener.getLocalPort(),
                                    "",
                                    null,
                                    "",
                                    6,
                                    0)));
            Files.writeString(
                    dir.resolve("runner.json"),
                    new Gson()
                            .toJson(
                                    Map.of(
                                            "point",
                                            "slow",
                                            "heartbeatSeconds",
                                            1,
                                            "staleSeconds",
                                            4,
                                            "schedules",
                                            List.of(
                                                    Map.of(
                                                            "profile",
                                                            profile,
                                                            "intervalSeconds",
                                                            1,
                                                            "failures",
                                                            1,
                                                            "retentionDays",
                                                            1)))));
            var clock = new SetClock(Instant.now());
            try (var runner = ScheduledRunner.open(dir, clock)) {
                runner.tick();
                try (var tcp = listener.accept();
                        var smtp = listener.accept()) {
                    clock.advance(2);
                    runner.tick();
                    var history = CheckEngine.snapshot(dir.resolve("runner/checks"));
                    assertEquals(1, history.size());
                    assertEquals(CheckRun.Status.RUNNING, history.getFirst().status());
                    smtp.getOutputStream()
                            .write(
                                    "220 fixture ESMTP\r\n"
                                            .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                }
                runner.drain();
                assertEquals(1, CheckEngine.snapshot(dir.resolve("runner/checks")).size());
            }
        }
    }

    static class SetClock extends Clock {
        volatile Instant now;

        SetClock(Instant now) {
            this.now = now;
        }

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId z) {
            return this;
        }

        public Instant instant() {
            return now;
        }

        void advance(int seconds) {
            now = now.plusSeconds(seconds);
        }
    }
}
