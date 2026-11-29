package de.neitzel.stalwartadminfx.checks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable run checkpoint. Times use UTC epoch milliseconds. Each phase belongs to this run,
 * inherits its target and deadline, and names its own measurement point.
 * @param id unique run identifier
 * @param profile owning profile identifier
 * @param target configured public target alias
 * @param source origin of the run
 * @param started start of the run
 * @param deadline absolute deadline for all phases
 * @param ended end time, or null while running
 * @param status current or terminal run state
 * @param measurementId configured runner measurement point ID, or null for desktop and older checkpoints
 * @param steps ordered measurements that have begun
 */
public record CheckRun(UUID id, UUID profile, String target, CheckPlan.Source source, long started,
                       long deadline, Long ended, Status status, List<Phase> steps, String measurementId) {
    /**
     * Creates an immutable checkpoint with a snapshot of its phase list.
     * @param id unique run identifier
     * @param profile stable profile identifier
     * @param target public target alias
     * @param source manual or scheduled trigger
     * @param started start in UTC epoch milliseconds
     * @param deadline absolute deadline in UTC epoch milliseconds
     * @param ended end in UTC epoch milliseconds, or null while running
     * @param status active or terminal status
     * @param steps immutable phases in execution order
     * @throws NullPointerException if a required value or phase is null
     */
    public CheckRun(UUID id, UUID profile, String target, CheckPlan.Source source, long started,
                    long deadline, Long ended, Status status, List<Phase> steps) {
        this(id, profile, target, source, started, deadline, ended, status, steps, null);
    }

    /** Identifies the standalone runner which started this measurement.
     * @return configured runner ID or null for desktop and legacy checkpoints */
    @Override public String measurementId() { return measurementId; }

    /**
     * Creates an immutable checkpoint with a snapshot of its phase list.
     * @param id unique run identifier
     * @param profile stable profile identifier
     * @param target public target alias
     * @param source manual or scheduled trigger
     * @param started start in UTC epoch milliseconds
     * @param deadline absolute deadline in UTC epoch milliseconds
     * @param ended end in UTC epoch milliseconds, or null while running
     * @param status active or terminal status
     * @param steps immutable phases in execution order
     * @param measurementId configured runner ID or null for legacy and desktop checkpoints
     * @throws NullPointerException if a required value or phase is null
     */
    public CheckRun {
        java.util.Objects.requireNonNull(id);
        java.util.Objects.requireNonNull(profile);
        java.util.Objects.requireNonNull(target);
        java.util.Objects.requireNonNull(source);
        java.util.Objects.requireNonNull(status);
        steps = List.copyOf(steps);
    }

    /**
     * Identifies this execution across its phase checkpoints.
     * @return unique run identifier
     */
    public UUID id() { return id; }

    /**
     * Identifies the owner of this history entry.
     * @return stable profile identifier
     */
    public UUID profile() { return profile; }

    /**
     * Names the configured measurement target.
     * @return public target alias
     */
    public String target() { return target; }

    /**
     * Identifies how this execution was requested.
     * @return manual or scheduled trigger
     */
    public CheckPlan.Source source() { return source; }

    /**
     * Timestamps the creation of the run.
     * @return start in UTC epoch milliseconds
     */
    public long started() { return started; }

    /**
     * Timestamps the deadline shared by all phases.
     * @return absolute deadline in UTC epoch milliseconds
     */
    public long deadline() { return deadline; }

    /**
     * Timestamps the last evidence for a terminal run.
     * @return end in UTC epoch milliseconds, or null while running
     */
    public Long ended() { return ended; }

    /**
     * Reports the current run outcome.
     * @return active or terminal status
     */
    public Status status() { return status; }

    /**
     * Lists the measurements that began in this run.
     * @return immutable phases in execution order
     */
    public List<Phase> steps() { return steps; }

    /** Distinguishes active measurements, evidence, administrative stops and crash recovery. */
    public enum Status {
        /** A run or phase is active. */
        RUNNING,
        /** Every required condition for this run or phase was observed. */
        SUCCESS,
        /** A measurement succeeded with a condition requiring attention. */
        WARNING,
        /** A measured condition failed or a probe raised an exception. */
        FAILED,
        /** No conclusive measurement was available. */
        NO_MEASUREMENT,
        /** An operator or an orderly engine shutdown stopped the run. */
        CANCELED,
        /** The shared deadline elapsed before completion. */
        TIMED_OUT,
        /** Recovery found a checkpoint from an unexpectedly terminated process. */
        INTERRUPTED
    }

    /**
     * An observed step within a run. Duration is the difference between its end and start.
     * @param name public step alias
     * @param point measurement location
     * @param started phase start in UTC epoch milliseconds
     * @param ended phase end or null while running
     * @param status observed phase state
     * @param evidence selected public technical data, empty for legacy checkpoints
     */
    public record Phase(String name, CheckPlan.Point point, long started, Long ended, Status status, String evidence) {
        /**
         * Creates a phase without additional evidence.
         * @param name public step alias
         * @param point measurement point
         * @param started start in epoch milliseconds
         * @param ended end in epoch milliseconds, or null while active
         * @param status phase state
         */
        public Phase(String name, CheckPlan.Point point, long started, Long ended, Status status) {
            this(name, point, started, ended, status, "");
        }

        /**
         * Reports technical details captured by the phase.
         * @return bounded public measurement data or an empty string
         */
        @Override public String evidence() { return evidence; }

        /**
         * Captures the timing and finding of one observed stage.
         * @param name public stage alias
         * @param point measurement point
         * @param started start in UTC epoch milliseconds
         * @param ended end in UTC epoch milliseconds, or null while running
         * @param evidence selected public data, null or empty for a metadata-only observation
         * @param status active or terminal phase status
         * @throws NullPointerException if name, point or status is null
         */
        public Phase {
            if (evidence == null) evidence = "";
            java.util.Objects.requireNonNull(name);
            java.util.Objects.requireNonNull(point);
            java.util.Objects.requireNonNull(status);
        }

        /**
         * Names the configured check stage.
         * @return public stage alias
         */
        public String name() { return name; }

        /**
         * Identifies the observation location.
         * @return measurement point
         */
        public CheckPlan.Point point() { return point; }

        /**
         * Timestamps the beginning of this stage.
         * @return start in UTC epoch milliseconds
         */
        public long started() { return started; }

        /**
         * Timestamps completion of this stage.
         * @return end in UTC epoch milliseconds, or null while running
         */
        public Long ended() { return ended; }

        /**
         * Reports the latest evidence for this phase.
         * @return active or terminal phase status
         */
        public Status status() { return status; }
    }

    /**
     * Finds the last successful measurement, including in an otherwise unsuccessful run.
     * @return latest successful phase, or empty before the first success
     */
    public Optional<Phase> lastSuccess() {
        return steps.reversed().stream().filter(phase -> phase.status() == Status.SUCCESS).findFirst();
    }

    /**
     * Adds a running phase to this checkpoint.
     * @param step configured step about to execute
     * @param now UTC epoch milliseconds
     * @return checkpoint with the added phase
     */
    CheckRun begin(CheckPlan.Step step, long now) {
        var phases = new ArrayList<>(steps);
        phases.add(new Phase(step.name(), step.point(), now, null, Status.RUNNING));
        return new CheckRun(id, profile, target, source, started, deadline, null, Status.RUNNING, phases, measurementId);
    }

    /**
     * Records the latest finding for the current phase and optionally closes the run.
     * @param finding measured or administrative result
     * @param now end of the observed interval in UTC epoch milliseconds
     * @param terminal whether to close the entire run
     * @return updated checkpoint
     */
    CheckRun record(Status finding, long now, boolean terminal) {
        return record(finding, now, terminal, "");
    }

    /**
     * Finishes a phase and attaches its observed public evidence.
     * @param finding measured or administrative outcome
     * @param now end in epoch milliseconds
     * @param terminal whether this observation closes the run
     * @param evidence bounded public projection of the measured data
     * @return updated checkpoint
     */
    CheckRun record(Status finding, long now, boolean terminal, String evidence) {
        var phases = new ArrayList<>(steps);
        if (!phases.isEmpty() && phases.getLast().status() == Status.RUNNING) {
            var phase = phases.removeLast();
            phases.add(new Phase(phase.name(), phase.point(), phase.started(), Math.max(now, phase.started()), finding, evidence));
        }
        return new CheckRun(id, profile, target, source, started, deadline, terminal ? Math.max(started, now) : null,
                terminal ? finding : Status.RUNNING, phases, measurementId);
    }
}
