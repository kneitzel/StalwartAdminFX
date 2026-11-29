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
 * @param steps ordered measurements that have begun
 */
public record CheckRun(UUID id, UUID profile, String target, CheckPlan.Source source, long started,
                       long deadline, Long ended, Status status, List<Phase> steps) {
    /** Makes each published checkpoint independent of later updates. */
    public CheckRun { steps = List.copyOf(steps); }

    /** Distinguishes active measurements, evidence, administrative stops and crash recovery. */
    public enum Status {
        /** A run or phase is active. */
        RUNNING,
        /** Every required condition for this run or phase was observed. */
        SUCCESS,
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
     */
    public record Phase(String name, CheckPlan.Point point, long started, Long ended, Status status) { }

    /**
     * Finds the last successful measurement, including in an otherwise unsuccessful run.
     * @return latest successful phase, or empty before the first success
     */
    public Optional<Phase> lastSuccess() {
        return steps.reversed().stream().filter(phase -> phase.status() == Status.SUCCESS).findFirst();
    }

    CheckRun begin(CheckPlan.Step step, long now) {
        var phases = new ArrayList<>(steps);
        phases.add(new Phase(step.name(), step.point(), now, null, Status.RUNNING));
        return new CheckRun(id, profile, target, source, started, deadline, null, Status.RUNNING, phases);
    }

    CheckRun record(Status finding, long now, boolean terminal) {
        var phases = new ArrayList<>(steps);
        if (!phases.isEmpty() && phases.getLast().status() == Status.RUNNING) {
            var phase = phases.removeLast();
            phases.add(new Phase(phase.name(), phase.point(), phase.started(), Math.max(now, phase.started()), finding));
        }
        return new CheckRun(id, profile, target, source, started, deadline, terminal ? Math.max(started, now) : null,
                terminal ? finding : Status.RUNNING, phases);
    }
}
