package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.net.jmap.stalwart.management.RegistryWriteResult;

import org.junit.jupiter.api.Test;

import java.util.*;

/** Exercises conflicts, permission checks and readback when changing the default domain. */
class DefaultDomainChangeTest {
    /** Creates the fixture for one default-setting reconciliation test. */
    DefaultDomainChangeTest() {}

    /** Mutable registry stand-in for the current setting and its last-moment authorization checks. */
    static final class Backend implements DefaultDomainChange.Backend {
        /** Starts with an active default domain and permission to change it. */
        Backend() {}

        /** Domain ID returned by the next settings read. */
        String actual = "a";
        /** Whether the target domain can become the default. */
        boolean active = true;
        /** Whether this profile still holds permission to update the setting. */
        boolean allowed = true;
        /** Makes the write outcome unknown after changing the fixture state. */
        boolean loseResponse;
        /** Revokes permission during the target activation check. */
        boolean closeOnCheck;
        /** Number of updates submitted to the registry. */
        int writes;

        /**
         * Reads the fixture's current domain setting.
         *
         * @return current default domain ID
         */
        @Override
        public String current() {
            return actual;
        }

        /**
         * Reports the current write permission.
         *
         * @return whether a change is permitted
         */
        @Override
        public boolean allowed() {
            return allowed;
        }

        /**
         * Samples domain activation and optionally revokes permission during the check.
         *
         * @param id candidate default domain ID
         * @return whether the target domain is active
         */
        @Override
        public boolean active(String id) {
            if (closeOnCheck) allowed = false;
            return active;
        }

        /**
         * Applies the requested setting and optionally loses the acknowledgement.
         *
         * @param id candidate default domain ID
         * @return applied or indeterminate registry result
         */
        @Override
        public RegistryWriteResult write(String id) {
            writes++;
            actual = id;
            return new RegistryWriteResult(
                    loseResponse
                            ? RegistryWriteResult.Status.UNKNOWN
                            : RegistryWriteResult.Status.APPLIED,
                    id,
                    null,
                    List.of());
        }
    }

    /**
     * Verifies that a fresh server value prevents the write and leaves the proposed value available for
     * review.
     *
     * @throws Exception if the settings operation fails
     */
    @Test
    void comparesTheBaselineAndPreservesProposalOnConflictWithoutWriting() throws Exception {
        var backend = new Backend();
        backend.actual = "new";
        var result = DefaultDomainChange.apply(backend, "a", "b", ignored -> {});
        assertEquals(DefaultDomainChange.Stage.CONFLICT, result.stage());
        assertEquals("new", result.observed());
        assertEquals("b", result.proposed());
        assertEquals(0, backend.writes);
    }

    /**
     * Confirms an ambiguous update by reading back the setting before permitting further action.
     *
     * @throws Exception if the settings operation fails
     */
    @Test
    void distinguishesAcknowledgementAndUnknownWriteAndReadsBackBeforeFurtherAction()
            throws Exception {
        var backend = new Backend();
        var events = new ArrayList<DefaultDomainChange.Stage>();
        backend.loseResponse = true;
        var result = DefaultDomainChange.apply(backend, "a", "b", events::add);
        assertEquals(List.of(DefaultDomainChange.Stage.UNKNOWN), events);
        assertEquals(DefaultDomainChange.Stage.RECONCILED, result.stage());
        assertEquals("b", result.observed());
        assertEquals(1, backend.writes);
    }

    /**
     * Blocks writes for inactive domains and for authority revoked after the initial check.
     *
     * @throws Exception if the settings operation fails
     */
    @Test
    void requiresActiveTargetsAndLastMomentAuthorization() throws Exception {
        var backend = new Backend();
        backend.active = false;
        assertEquals(
                DefaultDomainChange.Stage.BLOCKED,
                DefaultDomainChange.apply(backend, "a", "b", ignored -> {}).stage());
        backend.active = true;
        backend.closeOnCheck = true;
        assertEquals(
                DefaultDomainChange.Stage.BLOCKED,
                DefaultDomainChange.apply(backend, "a", "b", ignored -> {}).stage());
        assertEquals(0, backend.writes);
    }
}
