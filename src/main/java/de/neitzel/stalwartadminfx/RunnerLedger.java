package de.neitzel.stalwartadminfx;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Durable scheduling cursor, alarm state and public, replayable webhook outbox. */
final class RunnerLedger {
    /** Creates an empty runner ledger before saved schedules and events are restored. */
    RunnerLedger() {}

    /** Codec for checkpoint files owned by this runner. */
    private static final Gson JSON = new Gson();

    /** Last known schedule decisions indexed by profile ID. */
    final Map<UUID, Slot> slots = new LinkedHashMap<>();

    /** Retained alert, recovery, maintenance and availability transitions. */
    final List<Event> events = new ArrayList<>();

    /** Checkpoint format version. */
    int version = 1;

    /** Configured stable measurement location. */
    String point;

    /** Most recently published heartbeat in UTC epoch milliseconds. */
    long heartbeat;

    /** Persistent progress for a single scheduled profile. The claim is written before a send. */
    static final class Slot {
        /** Starts an unmeasured schedule slot before its first scheduled run. */
        Slot() {}

        /** Earliest time at which a new execution may start, in UTC epoch milliseconds. */
        long nextAt;

        /** Time of the durable reservation, null when no measurement is pending. */
        Long claimedAt;

        /** Exact journal run ID when the engine accepted the reservation. */
        UUID run;

        /** Current consecutive-failure count, saturated at the configured threshold. */
        int failures;

        /** Whether the external incident is open. */
        boolean alarm;

        /** Whether new measurements are currently muted. */
        boolean maintenance;

        /** Last completed measurement classification. */
        String result = "UNMEASURED";
    }

    /** A public monitoring transition. UUIDs enable deduplication after an uncertain export. */
    static final class Event {
        /** Creates an event record for a runner transition or a restored notification. */
        Event() {}

        /** Stable delivery identifier used by webhook receivers for deduplication. */
        UUID id;

        /** Fixed public transition code. */
        String kind;

        /** Owning target UUID, null for a point-wide transition. */
        UUID profile;

        /** UTC epoch milliseconds when the transition was observed. */
        long at;

        /** Whether the webhook acknowledged this event. */
        boolean exported;
    }

    /**
     * Reads the last atomic cursor, validating identity before accepting schedule decisions.
     *
     * @param file persistent state file
     * @param point stable deployment ID
     * @return state or fresh state for an initially empty deployment
     * @throws IOException if the state is unreadable, malformed or belongs to a different point
     */
    static RunnerLedger load(Path file, String point) throws IOException {
        try {
            var s = JSON.fromJson(Files.readString(file), RunnerLedger.class);
            if (s == null
                    || s.version != 1
                    || !point.equals(s.point)
                    || s.slots == null
                    || s.events == null
                    || s.slots.containsValue(null)
                    || s.events.contains(null)) throw new IOException("Invalid runner state");
            for (var slot : s.slots.values()) {
                if (slot.nextAt < 0
                        || slot.failures < 0
                        || slot.result == null
                        || slot.claimedAt == null && slot.run != null)
                    throw new IOException("Invalid runner schedule state");
                if (!"UNMEASURED".equals(slot.result))
                    de.neitzel.stalwartadminfx.checks.CheckRun.Status.valueOf(slot.result);
            }
            var ids = new HashSet<UUID>();
            for (var event : s.events) {
                if (event.id == null
                        || !ids.add(event.id)
                        || !Set.of(
                                        "ALARM",
                                        "RECOVERY",
                                        "RUNNER_GAP",
                                        "MAINTENANCE",
                                        "MAINTENANCE_END")
                                .contains(event.kind))
                    throw new IOException("Invalid runner event");
            }
            return s;
        } catch (NoSuchFileException missing) {
            var result = new RunnerLedger();
            result.point = point;
            return result;
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid runner state");
        }
    }

    /**
     * Appends an attributable event to the local transition history and exporter outbox.
     *
     * @param kind fixed code
     * @param profile schedule owner, null for runner-wide transitions
     * @param now measured UTC epoch milliseconds
     */
    void event(String kind, UUID profile, long now) {
        var e = new Event();
        e.id = UUID.randomUUID();
        e.kind = kind;
        e.profile = profile;
        e.at = now;
        events.add(e);
    }

    /**
     * Serializes the scheduling cursor and pending monitoring events for atomic replacement.
     *
     * @return JSON containing only configured labels, UUIDs, outcomes, counts and timestamps
     */
    String json() {
        return JSON.toJson(this);
    }

    /**
     * Replaces one complete state, metrics or journal document without publishing partial bytes.
     *
     * @param file final filename
     * @param content sanitized document
     * @param collectorReadable whether to grant read access to external users of a public metrics
     *     file
     * @throws IOException if atomic publication fails
     */
    static void publish(Path file, String content, boolean collectorReadable) throws IOException {
        var parent = file.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        var temp = Files.createTempFile(parent, ".runner-", ".tmp");
        try {
            Files.writeString(temp, content);
            if (collectorReadable
                    && Files.getFileAttributeView(
                                    temp, java.nio.file.attribute.PosixFileAttributeView.class)
                            != null)
                Files.setPosixFilePermissions(
                        temp, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
            Files.move(
                    temp,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
