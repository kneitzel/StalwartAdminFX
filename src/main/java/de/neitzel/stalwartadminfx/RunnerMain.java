package de.neitzel.stalwartadminfx;

import java.nio.file.Path;
import java.time.Clock;

/**
 * Headless entry point for scheduled measurements, one-pass execution and independent heartbeat
 * checks.
 */
public final class RunnerMain {

    /** Prevents instantiation of the command-line entry point. */
    private RunnerMain() {}

    /**
     * Starts one workspace runner or checks a separate process's heartbeat. Modes are daemon, once
     * and status. Status exits 0 when fresh and 2 when missing; startup or storage failures exit 1.
     *
     * @param args mode followed by the workspace directory
     */
    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("Usage: RunnerMain daemon|once|status WORKSPACE");
            System.exit(1);
        }
        try {
            var dir = Path.of(args[1]);
            var clock = Clock.systemUTC();
            if ("status".equals(args[0])) {
                int code = ScheduledRunner.status(dir, clock);
                System.out.println(code == 0 ? "RUNNING" : "RUNNER_MISSING");
                System.exit(code);
            }
            if (!"daemon".equals(args[0]) && !"once".equals(args[0]))
                throw new IllegalArgumentException();
            try (var runner = ScheduledRunner.open(dir, clock)) {
                var shutdown =
                        new Thread(
                                () -> {
                                    try {
                                        runner.close();
                                    } catch (java.io.IOException failed) {
                                        System.err.println("Runner journal finalization failed.");
                                    }
                                });
                Runtime.getRuntime().addShutdownHook(shutdown);
                try {
                    if ("once".equals(args[0])) {
                        runner.tick();
                        runner.drain();
                    } else
                        while (!Thread.currentThread().isInterrupted()) {
                            runner.tick();
                            Thread.sleep(1000L);
                        }
                } finally {
                    try {
                        Runtime.getRuntime().removeShutdownHook(shutdown);
                    } catch (IllegalStateException stopping) {
                    }
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (Exception failed) {
            System.err.println(
                    "Runner unavailable. Check configuration, journal lock and writable monitoring"
                            + " paths.");
            System.exit(1);
        }
    }
}
