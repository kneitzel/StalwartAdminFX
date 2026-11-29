package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.net.jmap.stalwart.management.RegistryWriteResult;

import org.junit.jupiter.api.Test;

import java.util.*;

class DefaultDomainChangeTest {
    static final class Backend implements DefaultDomainChange.Backend {
        String original = "a", actual = "a";
        boolean active = true, allowed = true, loseResponse, closeOnCheck;
        int writes;

        @Override
        public String current() {
            return actual;
        }

        @Override
        public boolean allowed() {
            return allowed;
        }

        @Override
        public boolean active(String id) {
            if (closeOnCheck) allowed = false;
            return active;
        }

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
