package de.neitzel.stalwartadminfx;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/**
 * Non-secret configuration loaded on startup by the headless runner.
 *
 * @param point stable measurement location ID
 * @param heartbeatSeconds maximum normal heartbeat interval
 * @param staleSeconds time without a heartbeat that identifies a missing runner
 * @param prometheusFile optional .prom path for a textfile collector
 * @param webhookUrlEnvironment optional variable containing the independent HTTPS endpoint
 * @param webhookTokenEnvironment optional variable containing its bearer token
 * @param managementCredentials management server profile IDs mapped to API key variable names
 * @param schedules per-target cadence, threshold, retention and maintenance
 */
record RunnerConfig(
        String point,
        int heartbeatSeconds,
        int staleSeconds,
        String prometheusFile,
        String webhookUrlEnvironment,
        String webhookTokenEnvironment,
        Map<UUID, String> managementCredentials,
        List<Schedule> schedules) {
    /**
     * Validates the endpoint references, unique schedules, monitoring point and heartbeat budgets.
     */
    RunnerConfig {
        if (point == null
                || !point.matches("[a-z][a-z0-9-]{0,63}")
                || heartbeatSeconds < 1
                || heartbeatSeconds > 300
                || staleSeconds <= heartbeatSeconds
                || staleSeconds > 86400)
            throw new IllegalArgumentException("Invalid runner heartbeat or point");
        if (prometheusFile != null && !prometheusFile.endsWith(".prom"))
            throw new IllegalArgumentException("Expected .prom exporter path");
        if (webhookTokenEnvironment != null && webhookUrlEnvironment == null)
            throw new IllegalArgumentException("Missing webhook URL reference");
        if (webhookUrlEnvironment != null) reference(webhookUrlEnvironment);
        if (webhookTokenEnvironment != null) reference(webhookTokenEnvironment);
        managementCredentials =
                managementCredentials == null ? Map.of() : Map.copyOf(managementCredentials);
        managementCredentials.values().forEach(RunnerConfig::reference);
        schedules = List.copyOf(schedules);
        if (schedules.isEmpty()
                || schedules.stream().map(Schedule::profile).distinct().count() != schedules.size())
            throw new IllegalArgumentException("Expected unique schedules");
    }

    /**
     * Identifies an absolute UTC maintenance interval.
     *
     * @param from inclusive RFC 3339 instant
     * @param until exclusive RFC 3339 instant
     */
    record Window(String from, String until) {
        /** Verifies the boundary instants and their order. */
        Window {
            if (!Instant.parse(from).isBefore(Instant.parse(until)))
                throw new IllegalArgumentException("Empty maintenance interval");
        }

        /**
         * Tests the inclusive start and exclusive end of this maintenance window.
         *
         * @param time timestamp being scheduled
         * @return whether execution is muted at this time
         */
        boolean contains(Instant time) {
            return !time.isBefore(Instant.parse(from)) && time.isBefore(Instant.parse(until));
        }
    }

    /**
     * Recurring probe settings.
     *
     * @param profile UUID in the protocol or mail target catalog
     * @param intervalSeconds minimum interval between starts
     * @param failures consecutive failed or unavailable measurements required for an alarm
     * @param retentionDays number of days to retain terminal results
     * @param maintenance absolute intervals suppressing new measurements
     */
    record Schedule(
            UUID profile,
            int intervalSeconds,
            int failures,
            int retentionDays,
            List<Window> maintenance) {
        /** Rejects an invalid recurrence, threshold or history budget. */
        Schedule {
            Objects.requireNonNull(profile);
            if (intervalSeconds < 1
                    || intervalSeconds > 31536000
                    || failures < 1
                    || failures > 1000
                    || retentionDays < 1
                    || retentionDays > 3650) throw new IllegalArgumentException("Invalid schedule");
            maintenance = maintenance == null ? List.of() : List.copyOf(maintenance);
        }
    }

    /**
     * Checks the name of an environment variable used for runtime credential resolution.
     *
     * @param name non-secret reference
     */
    private static void reference(String name) {
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*"))
            throw new IllegalArgumentException("Invalid credential reference");
    }

    /**
     * Reads and validates the complete configuration before booting the scheduler.
     *
     * @param directory workspace
     * @return configured measurement point and schedules
     * @throws IOException if loading or validation fails
     */
    static RunnerConfig load(Path directory) throws IOException {
        try {
            return Objects.requireNonNull(
                    new Gson()
                            .fromJson(
                                    Files.readString(directory.resolve("runner.json")),
                                    RunnerConfig.class));
        } catch (RuntimeException ex) {
            throw new IOException("Invalid runner configuration");
        }
    }
}
