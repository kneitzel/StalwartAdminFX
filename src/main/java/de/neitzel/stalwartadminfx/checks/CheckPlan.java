package de.neitzel.stalwartadminfx.checks;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * An ordered diagnostic plan for one configured profile and target.
 * @param profile opaque identifier of the profile owning this history
 * @param target public configuration alias for the target
 * @param timeout maximum duration of the complete run, at millisecond precision
 * @param steps ordered measurements, ending at the first unsuccessful finding
 */
public record CheckPlan(UUID profile, String target, Duration timeout, List<Step> steps) {
    private static final Pattern ALIAS = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    /**
     * Validates timing and freezes the ordered steps at configuration time.
     * @param profile stable profile identifier
     * @param target public target alias
     * @param timeout positive run duration at millisecond precision
     * @param steps immutable list of configured steps
     * @throws NullPointerException if a required value or step is null
     * @throws IllegalArgumentException if the alias, duration or step count is invalid
     * @throws ArithmeticException if the timeout overflows milliseconds
     */
    public CheckPlan {
        Objects.requireNonNull(profile);
        requireAlias(target);
        if (timeout.toMillis() < 1) throw new IllegalArgumentException("A positive timeout is required");
        steps = List.copyOf(steps);
        if (steps.isEmpty()) throw new IllegalArgumentException("A plan needs at least one step");
    }

    /**
     * Identifies the profile owning each execution.
     * @return stable profile identifier
     */
    public UUID profile() { return profile; }

    /**
     * Identifies the planned measurement target.
     * @return public target alias
     */
    public String target() { return target; }

    /**
     * Specifies the budget shared by every step.
     * @return positive run duration at millisecond precision
     */
    public Duration timeout() { return timeout; }

    /**
     * Defines the ordered diagnostics to perform.
     * @return immutable list of configured steps
     */
    public List<Step> steps() { return steps; }

    /**
     * Validates public aliases used in stored checkpoints.
     * @param alias configured target or step identifier
     * @throws NullPointerException if the alias is null
     * @throws IllegalArgumentException for an unsupported alias
     */
    private static void requireAlias(String alias) {
        if (!ALIAS.matcher(alias).matches()) throw new IllegalArgumentException("Expected a public configuration alias");
    }

    /** Origin of a run request recorded for correlation. */
    public enum Source {
        /** Requested directly by an operator. */
        MANUAL,
        /** Requested by a scheduled runner. */
        SCHEDULED
    }

    /** Location from which a measurement was taken. */
    public enum Point {
        /** Observed from the desktop process. */
        DESKTOP,
        /** Observed from an independent monitoring runner. */
        RUNNER,
        /** Observed by the managed server. */
        SERVER
    }

    /** Structured evidence an adapter can persist without including credential or message data. */
    public enum Finding {
        /** The expected condition was observed. */
        SUCCESS,
        /** The check established a failure. */
        FAILED,
        /** The check could not obtain a measurement. */
        NO_MEASUREMENT
    }

    /** Performs an interruptible measurement and releases its resources before returning. */
    @FunctionalInterface
    public interface Probe {
        /**
         * Evaluates the configured target on a dedicated worker thread.
         * @param deadline absolute deadline shared by all stages of the run
         * @return structured finding for the history
         * @throws Exception if the measurement fails or cancellation interrupts the probe
         */
        Finding measure(Instant deadline) throws Exception;
    }

    /**
     * A single measurement with a stable, non-sensitive configuration name.
     * @param name public stage alias for display and correlation
     * @param point location of the measurement
     * @param probe in-memory operation, excluded from history serialization
     */
    public record Step(String name, Point point, Probe probe) {
        /**
         * Validates the public alias and the measurement configuration.
         * @param name public step alias
         * @param point configured measurement point
         * @param probe interruptible operation for this step
         * @throws NullPointerException if any component is null
         * @throws IllegalArgumentException if the stage alias is invalid
         */
        public Step {
            requireAlias(name);
            Objects.requireNonNull(point);
            Objects.requireNonNull(probe);
        }

        /**
         * Identifies this step in the recorded history.
         * @return public step alias
         */
        public String name() { return name; }

        /**
         * Identifies where the probe observes its target.
         * @return configured measurement point
         */
        public Point point() { return point; }

        /**
         * Supplies the in-memory measurement implementation.
         * @return interruptible operation for this step
         */
        public Probe probe() { return probe; }
    }
}
