package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;

import de.neitzel.stalwartadminfx.checks.CheckEngine;
import de.neitzel.stalwartadminfx.checks.protocol.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Exercises the headless runner through a separate JVM and persistent check history. */
class RunnerProcessTest {
    /** Creates the fixture for one runner process test. */
    RunnerProcessTest() {}

    /**
     * Starts and restarts a runner process and verifies that measurements continue without a desktop.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the runner process or its persistent workspace cannot be exercised
     */
    @Test
    void daemonMeasuresWithoutDesktopAndContinuesAfterProcessRestart(@TempDir Path dir)
            throws Exception {
        var id = UUID.randomUUID();
        try (var listener = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            ProtocolTargets.save(
                    dir,
                    List.of(
                            new ProtocolTarget(
                                    id,
                                    "Local TCP",
                                    "listener",
                                    ProtocolTarget.Method.TCP,
                                    "127.0.0.1",
                                    listener.getLocalPort(),
                                    "",
                                    null,
                                    "",
                                    2,
                                    0)));
            Files.writeString(
                    dir.resolve("runner.json"),
                    new Gson()
                            .toJson(
                                    Map.of(
                                            "point",
                                            "lab-process",
                                            "heartbeatSeconds",
                                            1,
                                            "staleSeconds",
                                            4,
                                            "schedules",
                                            List.of(
                                                    Map.of(
                                                            "profile",
                                                            id,
                                                            "intervalSeconds",
                                                            2,
                                                            "failures",
                                                            1,
                                                            "retentionDays",
                                                            10)))));
            for (int pass = 1; pass <= 2; pass++) {
                var process =
                        new ProcessBuilder(
                                        Path.of(System.getProperty("java.home"), "bin", "java")
                                                .toString(),
                                        "-Djava.awt.headless=true",
                                        "-cp",
                                        System.getProperty(
                                                "surefire.test.class.path",
                                                System.getProperty("java.class.path")),
                                        RunnerMain.class.getName(),
                                        "daemon",
                                        dir.toString())
                                .redirectErrorStream(true)
                                .redirectOutput(dir.resolve("runner-output").toFile())
                                .start();
                try {
                    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                    while (process.isAlive()
                            && System.nanoTime() < end
                            && CheckEngine.snapshot(dir.resolve("runner/checks")).stream()
                                            .filter(
                                                    run ->
                                                            run.status()
                                                                    == de.neitzel.stalwartadminfx
                                                                            .checks.CheckRun.Status
                                                                            .SUCCESS)
                                            .count()
                                    < pass) Thread.sleep(100);
                    assertTrue(process.isAlive(), Files.readString(dir.resolve("runner-output")));
                    assertTrue(
                            CheckEngine.snapshot(dir.resolve("runner/checks")).stream()
                                            .filter(
                                                    run ->
                                                            run.status()
                                                                    == de.neitzel.stalwartadminfx
                                                                            .checks.CheckRun.Status
                                                                            .SUCCESS)
                                            .count()
                                    >= pass);
                    assertEquals(0, ScheduledRunner.status(dir, Clock.systemUTC()));
                } finally {
                    process.destroy();
                    if (!process.waitFor(5, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                        process.waitFor();
                    }
                }
            }
            var saved = CheckEngine.snapshot(dir.resolve("runner/checks"));
            assertTrue(
                    saved.stream()
                            .allMatch(
                                    r ->
                                            "lab-process".equals(r.measurementId())
                                                    && r.source()
                                                            == de.neitzel.stalwartadminfx.checks
                                                                    .CheckPlan.Source.SCHEDULED));
        }
    }
}
