package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.management.RegistryWriteResult;

import java.util.Objects;
import java.util.function.Consumer;

/** Compares, applies and reconciles one explicitly confirmed Stalwart default-domain change. */
final class DefaultDomainChange {
    /** Operator-visible phases of the write and subsequent reconciliation. */
    enum Stage {
        /** Current setting differs from the confirmation baseline. */
        CONFLICT,
        /** Target, write contract or authorization failed preflight. */
        BLOCKED,
        /** Server explicitly declined the write. */
        REJECTED,
        /** The response did not confirm the outcome. */
        UNKNOWN,
        /** Server acknowledged the patch and a separate Get confirms it. */
        VERIFIED,
        /** A fresh Get confirms the desired value after an inconclusive response. */
        RECONCILED,
        /** The requested value differs from the separate readback. */
        DIFFERENT
    }

    /**
     * Audit data for one comparison, including the proposal after a conflict.
     * @param stage application or reconciliation outcome
     * @param observed most recently observed current domain ID, null when unavailable
     * @param proposed explicitly selected target domain ID
     */
    record Result(Stage stage, String observed, String proposed) {}

    /** Session-bound read/write capability used once for each confirmed action. */
    interface Backend {
        /** Checks local and remote write prerequisites.
         * @return whether the editor, session and qualified write capability remain active */
        boolean allowed();

        /** Reads the current settings singleton.
         * @return most recent SystemSettings.defaultDomainId, possibly null */
        String current();

        /**
         * Checks an explicitly selected domain against fresh registry data.
         * @param id selected x:Domain ID
         * @return whether the domain is visible and enabled
         */
        boolean active(String id);

        /**
         * Issues the sole registry patch for this confirmation.
         * @param id target x:Domain ID
         * @return server or transport outcome
         */
        RegistryWriteResult write(String id);
    }

    /** Keeps the default-domain workflow behind its static entry points. */
    private DefaultDomainChange() {}

    /**
     * Revalidates source and target, issues at most one patch and performs independent readback.
     * @param backend write-capable backend for the same authenticated session
     * @param baseline original value shown at confirmation
     * @param proposed selected new value
     * @param progress receives UNKNOWN before attempting to recover an inconclusive result
     * @return measured outcome retaining the proposal
     */
    static Result apply(
            Backend backend, String baseline, String proposed, Consumer<Stage> progress) {
        Objects.requireNonNull(proposed);
        if (!backend.allowed()) return new Result(Stage.BLOCKED, baseline, proposed);
        var current = backend.current();
        if (!Objects.equals(baseline, current))
            return new Result(Stage.CONFLICT, current, proposed);
        if (!backend.active(proposed) || !backend.allowed())
            return new Result(Stage.BLOCKED, current, proposed);
        boolean unknown;
        try {
            var result = backend.write(proposed);
            if (result.status() == RegistryWriteResult.Status.REFUSED
                    || result.status() == RegistryWriteResult.Status.REJECTED)
                return new Result(Stage.REJECTED, current, proposed);
            unknown = result.status() == RegistryWriteResult.Status.UNKNOWN;
        } catch (RuntimeException disconnected) {
            unknown = true;
        }
        if (unknown) progress.accept(Stage.UNKNOWN);
        try {
            var observed = backend.current();
            var stage =
                    proposed.equals(observed)
                            ? (unknown ? Stage.RECONCILED : Stage.VERIFIED)
                            : Stage.DIFFERENT;
            return new Result(stage, observed, proposed);
        } catch (RuntimeException unreadable) {
            return new Result(Stage.UNKNOWN, null, proposed);
        }
    }
}
