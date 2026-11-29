package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.management.RegistryWriteResult;
import de.neitzel.net.jmap.stalwart.management.RegistryWriter.Kind;

import java.util.*;

/**
 * Session-local directory draft. Changes retain their owners, original values and readback
 * evidence.
 */
final class DirectoryPlan {
    /** Starts an empty draft for the current editor and authenticated identity. */
    DirectoryPlan() {}

    /** Qualified field or operation selected by the operator. */
    enum Field {
        /** Account, domain or list name. */
        NAME,
        /** Description of the owner. */
        DESCRIPTION,
        /** Activation of a domain. */
        ENABLE,
        /** Exact address in a mailing list. */
        RECIPIENT,
        /** Group ID under an individual user's memberGroupIds. */
        MEMBERSHIP,
        /** Embedded email alias at its original numeric storage key. */
        ALIAS,
        /** Creation with a name, optional domain and qualified account variant. */
        CREATE,
        /** Server-computed identity field displayed for inspection. */
        READ_ONLY
    }

    /** Per-item outcome following explicit operator confirmation. */
    enum Status {
        /** Awaiting confirmation. */
        READY,
        /** Independently observed the proposed value. */
        VERIFIED,
        /** Current field differs from the draft baseline. */
        CONFLICT,
        /** Server explicitly rejected this write. */
        REJECTED,
        /** Local access or field contract refuses the write. */
        REFUSED,
        /** Write may have happened; only reconciliation is permitted. */
        UNKNOWN,
        /** An accepted write did not read back as proposed. */
        MISMATCH,
        /** Cannot establish pre-write state; no mutation attempted. */
        READ_FAILED
    }

    /**
     * Registry identity and operator-visible owner.
     *
     * @param kind qualified registry kind
     * @param id existing server ID, null for a new object
     * @param variant account discriminator, empty for single-variant types
     * @param label human-readable owner for the comparison and outcome
     */
    record Target(Kind kind, String id, String variant, String label) {}

    /**
     * One confirmed unit of comparison.
     *
     * @param target owner of the actual patch
     * @param field selected operation
     * @param key exact member address, group ID or alias key
     * @param before previously observed value, null for absence
     * @param after proposed value, null for removal
     */
    record Change(Target target, Field field, String key, Object before, Object after) {}

    /**
     * Per-change result with original proposal left intact.
     *
     * @param change before/after comparison
     * @param status independently classified outcome
     * @param observed field value obtained on last read
     * @param resultId confirmed or pending object ID for readback
     * @param error registry error type or empty
     */
    record Line(Change change, Status status, Object observed, String resultId, String error) {}

    /** Account-scoped access used by the worker. */
    interface Gateway {
        /**
         * Reads only the field or natural key touched by the change.
         *
         * @param change selected operation
         * @param id known object ID, null for creation preflight or lost creation response
         * @return observed field value or null for absence
         */
        Object read(Change change, String id);

        /**
         * Issues a single qualified registry mutation.
         *
         * @param change confirmed change
         * @return per-object write outcome
         */
        RegistryWriteResult write(Change change);
    }

    /** Ordered patch proposals retained until review and application. */
    private final List<Line> lines = new ArrayList<>();

    /**
     * Captures a local proposal, replacing a prior unconfirmed edit of the same field.
     *
     * @param change source identity, baseline and proposal
     */
    void stage(Change change) {
        for (int i = 0; i < lines.size(); i++) {
            var prior = lines.get(i);
            if (prior.change().target().equals(change.target())
                    && prior.change().field() == change.field()
                    && prior.change().key().equals(change.key())) {
                if (locked(prior))
                    throw new IllegalStateException("Reconcile this operation first");
                lines.set(i, new Line(change, Status.READY, null, null, ""));
                return;
            }
        }
        lines.add(new Line(change, Status.READY, null, null, ""));
    }

    /**
     * Returns the ordered local comparison.
     *
     * @return detached copy of proposals and outcomes
     */
    List<Line> lines() {
        return List.copyOf(lines);
    }

    /**
     * Removes a correctable proposal.
     *
     * @param index selected comparison row
     */
    void remove(int index) {
        if (!locked(lines.get(index))) lines.remove(index);
    }

    /**
     * Prevents repetition of confirmed or possibly executed mutations.
     *
     * @param line comparison row
     * @return true while only reading is meaningful
     */
    private static boolean locked(Line line) {
        return switch (line.status()) {
            case VERIFIED, UNKNOWN, MISMATCH -> true;
            default -> false;
        };
    }

    /**
     * Sends each still-ready change once on the calling worker, comparing the current field first.
     *
     * @param api live identity-bound gateway
     */
    void apply(Gateway api) {
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (line.status() != Status.READY) continue;
            var c = line.change();
            if (c.field() == Field.READ_ONLY) {
                lines.set(i, new Line(c, Status.REFUSED, null, null, "readOnly"));
                continue;
            }
            Object baseline;
            try {
                baseline = api.read(c, c.target().id());
            } catch (RuntimeException failed) {
                lines.set(i, new Line(c, Status.READ_FAILED, null, null, ""));
                continue;
            }
            if (!Objects.equals(baseline, c.before())) {
                lines.set(i, new Line(c, Status.CONFLICT, baseline, null, ""));
                continue;
            }
            RegistryWriteResult result;
            try {
                result = api.write(c);
            } catch (RuntimeException unknown) {
                lines.set(
                        i, reconcile(api, new Line(c, Status.UNKNOWN, null, c.target().id(), "")));
                continue;
            }
            var status =
                    switch (result.status()) {
                        case APPLIED -> Status.MISMATCH;
                        case UNKNOWN -> Status.UNKNOWN;
                        case REJECTED -> Status.REJECTED;
                        case REFUSED -> Status.REFUSED;
                    };
            line =
                    new Line(
                            c,
                            status,
                            null,
                            result.id() == null ? c.target().id() : result.id(),
                            Objects.toString(result.code(), ""));
            lines.set(
                    i,
                    status == Status.UNKNOWN || status == Status.MISMATCH
                            ? reconcile(api, line)
                            : line);
        }
    }

    /**
     * Re-reads all unresolved rows without executing a write. Conflicting/rejected edits obtain a
     * fresh baseline and require a separate confirmation.
     *
     * @param api live identity-bound gateway
     */
    void review(Gateway api) {
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            if (line.status() == Status.VERIFIED) continue;
            if (locked(line)) {
                lines.set(i, reconcile(api, line));
                continue;
            }
            var c = line.change();
            if (c.field() == Field.READ_ONLY) continue;
            try {
                var current = api.read(c, c.target().id());
                if ((c.field() == Field.CREATE && current != null)
                        || (c.field() == Field.ALIAS
                                && (c.before() == null) != (current == null))) {
                    lines.set(i, new Line(c, Status.CONFLICT, current, null, ""));
                    continue;
                }
                lines.set(
                        i,
                        new Line(
                                new Change(c.target(), c.field(), c.key(), current, c.after()),
                                Status.READY,
                                current,
                                null,
                                ""));
            } catch (RuntimeException failed) {
                lines.set(i, new Line(c, Status.READ_FAILED, null, null, ""));
            }
        }
    }

    /**
     * Performs independent readback of an accepted or indeterminate write.
     *
     * @param api authenticated reader
     * @param line previously dispatched operation
     * @return observed result; an unidentified created object never becomes confirmed ownership
     */
    private static Line reconcile(Gateway api, Line line) {
        var c = line.change();
        try {
            var value = api.read(c, line.resultId());
            boolean identified = c.field() != Field.CREATE || line.resultId() != null;
            return new Line(
                    c,
                    identified && Objects.equals(c.after(), value)
                            ? Status.VERIFIED
                            : line.status(),
                    value,
                    line.resultId(),
                    line.error());
        } catch (RuntimeException failed) {
            return new Line(c, Status.UNKNOWN, null, line.resultId(), line.error());
        }
    }
}
