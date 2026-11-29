package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.RegistryWriteResult;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** Exercises dependency ordering, uncertain outcomes and ownership checks during domain deletion. */
class DomainDeletionTest {
    /** Mutable registry snapshot shared by plan reads and simulated writes. */
    final DirectoryIndex.Data data = new DirectoryIndex.Data();
    /** Effects actually dispatched to the simulated registry, in dispatch order. */
    final List<DeletionPlan.Step> sent = new CopyOnWriteArrayList<>();
    /** Deletion progress notifications collected by the observer. */
    final List<DomainDeletion.View> events = new CopyOnWriteArrayList<>();
    /** Whether the owning profile session is still current. */
    volatile boolean active = true;
    /** Whether direct verification can prove a previously unresolved blocker is absent. */
    boolean verifiedMissing;
    /** Simulates a registry reply for a dispatched step, including ambiguous outcomes. */
    java.util.function.Function<DeletionPlan.Step, RegistryWriteResult> reply = s -> applied(s);
    /** Fixture access adapter exposing the mutable snapshot and recorded writes to the deletion controller. */
    final DomainDeletion.Access access =
            new DomainDeletion.Access() {
                /**
                 * Rebuilds the preview from current fixture data.
                 *
                 * @return fresh deletion plan
                 */
                public DeletionPlan read() {
                    return plan();
                }

                /**
                 * Rechecks a blocker directly when possible and otherwise consults the current snapshot.
                 *
                 * @param step selected effect in the deletion plan
                 * @param plan current deletion preview
                 * @return observed state of the selected step
                 */
                @Override public DeletionPlan.Observation verify(DeletionPlan.Step step, DeletionPlan plan) {
                    if (step.effect()==DeletionPlan.Effect.BLOCKER)
                        return verifiedMissing && step.key().equals("x:Account") ? DeletionPlan.Observation.ABSENT : DeletionPlan.Observation.INCONCLUSIVE;
                    return plan.observe(step);
                }

                /**
                 * Checks whether the fixture's owning session remains active.
                 *
                 * @return whether writes can still use this session
                 */
                public boolean current() {
                    return active;
                }

                /**
                 * Records one dispatch and obtains the simulated registry reply asynchronously.
                 *
                 * @param step selected effect in the deletion plan
                 * @return future registry outcome
                 */
                public CompletableFuture<RegistryWriteResult> write(DeletionPlan.Step step) {
                    sent.add(step);
                    return CompletableFuture.supplyAsync(() -> reply.apply(step));
                }
            };

    /** Seeds a disposable domain, an owned group and a foreign account with references to both. */
    DomainDeletionTest() {
        data.defaultDomain = "else";
        data.settingsKnown = true;
        data.domains.put("d", new DirectoryDomain("d", "example.test", true, Set.of(), null, null));
        data.domains.put(
                "else", new DirectoryDomain("else", "other.test", true, Set.of(), null, null));
        data.accounts.put("g", account("g", "Group", "d", Set.of(), Map.of()));
        var alias =
                new EmailAlias(
                        new DirectoryReference("x:Account", "u"),
                        "4",
                        "extra",
                        ref("d"),
                        false,
                        null);
        data.accounts.put(
                "u",
                account(
                        "u",
                        "User",
                        "else",
                        Set.of(new DirectoryReference("x:Account", "g")),
                        Map.of("4", alias)));
    }

    /**
     * Builds a fully loaded deletion preview from the mutable fixture snapshot.
     *
     * @return current plan for the disposable domain
     */
    DeletionPlan plan() {
        return new DeletionPlan(
                "d",
                new DirectoryLoad.State(
                        new DirectoryIndex(data),
                        null,
                        0,
                        0,
                        Map.of(),
                        Map.of(),
                        true,
                        false,
                        Instant.now()),
                p -> true);
    }

    /**
     * Constructs a registry reference to a domain.
     *
     * @param id registry domain ID
     * @return typed domain reference
     */
    static DirectoryReference ref(String id) {
        return new DirectoryReference("x:Domain", id);
    }

    /**
     * Creates a fixture account with the selected primary domain, memberships and aliases.
     *
     * @param id registry account ID
     * @param type registry account variant
     * @param domain registry ID of the account's primary domain
     * @param groups group memberships assigned to the account
     * @param aliases aliases keyed by their registry storage keys
     * @return fixture account
     */
    static DirectoryAccount account(
            String id,
            String type,
            String domain,
            Set<DirectoryReference> groups,
            Map<String, EmailAlias> aliases) {
        return new DirectoryAccount(
                id, type, id, id + "@test", ref(domain), null, null, groups, aliases, null, null);
    }

    /**
     * Applies a supported deletion effect to the mutable snapshot.
     *
     * @param step selected effect in the deletion plan
     * @return acknowledgement for the affected object
     */
    RegistryWriteResult applied(DeletionPlan.Step step) {
        var u = data.accounts.get("u");
        switch (step.effect()) {
            case ALIAS ->
                    data.accounts.put("u", account("u", "User", "else", u.groups(), Map.of()));
            case MEMBERSHIP ->
                    data.accounts.put("u", account("u", "User", "else", Set.of(), u.aliases()));
            case DESTROY -> {
                if (step.id().equals("d")) data.domains.remove("d");
                else data.accounts.remove(step.id());
            }
            default -> fail("Informational row dispatched");
        }
        return new RegistryWriteResult(
                RegistryWriteResult.Status.APPLIED, step.id(), null, List.of());
    }

    /**
     * Checks that only approved relationships are removed before owned objects and finally the domain.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test
    void deletesOnlySelectedRelationshipsThenOwnedObjectsAndDomainLast() throws Exception {
        var run = new DomainDeletion(access, events::add);
        run.refresh().get();
        run.selectAll(true);
        run.start().get(3, TimeUnit.SECONDS);
        assertEquals(
                List.of(
                        DeletionPlan.Effect.ALIAS,
                        DeletionPlan.Effect.MEMBERSHIP,
                        DeletionPlan.Effect.DESTROY,
                        DeletionPlan.Effect.DESTROY),
                sent.stream().map(DeletionPlan.Step::effect).toList());
        assertEquals("d", sent.getLast().id());
        assertTrue(data.accounts.containsKey("u"));
        assertTrue(data.accounts.get("u").aliases().isEmpty());
        assertTrue(data.accounts.get("u").groups().isEmpty());
        assertEquals(
                4,
                run.view().rows().stream()
                        .filter(r -> r.status() == DomainDeletion.Status.DONE)
                        .count());
    }

    /**
     * Prevents replay of ambiguous writes and unchecked dependencies.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test
    void unknownAndUnseenLinksDoNotReplay() throws Exception {
        data.accounts.clear();
        var run = new DomainDeletion(access, events::add);
        run.refresh().get();
        reply =
                s ->
                        new RegistryWriteResult(
                                RegistryWriteResult.Status.UNKNOWN, s.id(), "transport", List.of());
        run.start().get();
        run.start().get();
        assertEquals(1, sent.size());
        assertEquals(DomainDeletion.Status.UNKNOWN, run.view().rows().getLast().status());
        run.refresh().get();
        reply =
                s ->
                        new RegistryWriteResult(
                                RegistryWriteResult.Status.REJECTED,
                                s.id(),
                                "objectIsLinked",
                                List.of(new DirectoryReference("x:Unknown", "hidden")));
        run.start().get();
        assertEquals(2, sent.size());
        assertEquals(DeletionPlan.Effect.BLOCKER, run.view().rows().getFirst().step().effect());
        assertFalse(run.view().rows().getFirst().selected());
        run.refresh().get();
        run.selectAll(true);
        run.start().get();
        assertEquals(2, sent.size());
    }

    /**
     * Preserves a foreign account's alias as a locked dependency when its variant cannot be handled
     * safely.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test void unknownForeignAccountVariantMakesItsAliasAnExplicitLockedDependency() throws Exception {
        var external=data.accounts.get("u");
        data.accounts.put("u",account("u","FutureVariant","else",Set.of(),external.aliases()));
        var run=new DomainDeletion(access,events::add);
        run.refresh().get();
        assertTrue(run.view().rows().stream().anyMatch(row->row.step().effect()==DeletionPlan.Effect.BLOCKER && row.step().id().equals("u")));
        run.selectAll(true);run.start().get();
        assertTrue(sent.stream().noneMatch(step->step.domain() || step.id().equals("u")));
    }

    /**
     * Rechecks an unresolved registry blocker and unlocks deletion only after a direct absence result.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test void previouslyUnresolvableServerBlockerClearsOnlyAfterDirectNotFound() throws Exception {
        data.accounts.clear();
        var run=new DomainDeletion(access,events::add);
        run.refresh().get();
        reply=step->new RegistryWriteResult(RegistryWriteResult.Status.REJECTED,step.id(),"objectIsLinked",
                List.of(new DirectoryReference("x:Account","elsewhere")));
        run.start().get();run.refresh().get();run.start().get();assertEquals(1,sent.size());
        verifiedMissing=true;
        run.refresh().get();reply=this::applied;run.start().get();
        assertEquals(2,sent.size());assertFalse(data.domains.containsKey("d"));
    }

    /**
     * Protects the default domain and rejects changes to an object's ownership after preview.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test
    void protectsDefaultDomainAndRejectsChangedOwnership() throws Exception {
        var run = new DomainDeletion(access, events::add);
        run.refresh().get();
        run.selectAll(true);
        data.defaultDomain = "d";
        run.start().get();
        assertTrue(sent.isEmpty());
        data.defaultDomain = "else";
        run.refresh().get();
        run.selectAll(true);
        data.accounts.put("g", account("g", "Group", "else", Set.of(), Map.of()));
        run.start().get();
        assertFalse(sent.stream().anyMatch(s -> s.id().equals("g") || s.id().equals("d")));
        assertTrue(data.accounts.containsKey("g"));
    }

    /**
     * Verifies cancellation and duplicate starts cannot dispatch the same effect twice.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test
    void cancellationAndDoubleStartDoNotDispatchAnotherEffect() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        reply =
                s -> {
                    started.countDown();
                    try {
                        release.await(3, TimeUnit.SECONDS);
                    } catch (InterruptedException failure) {
                        throw new AssertionError(failure);
                    }
                    return applied(s);
                };
        var run = new DomainDeletion(access, events::add);
        run.refresh().get();
        run.selectAll(true);
        var inProgress = run.start();
        assertTrue(started.await(2, TimeUnit.SECONDS));
        // The transport returns immediately with a future while the server decides the outcome.
        run.start().get();
        run.cancel();
        run.start().get();
        release.countDown();
        inProgress.get();
        assertEquals(1, sent.size());
        assertTrue(data.domains.containsKey("d"));
    }

    /**
     * Keeps indirectly linked users as optional membership edits ahead of destructive steps.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test
    void linkedUserBecomesUnselectedMembershipAtTheFront() throws Exception {
        var user = data.accounts.get("u");
        data.accounts.put("u", account("u", "User", "else", Set.of(), user.aliases()));
        var run = new DomainDeletion(access, events::add);
        run.refresh().get();
        var group =
                run.view().rows().stream()
                        .map(DomainDeletion.Row::step)
                        .filter(s -> s.id().equals("g"))
                        .findFirst()
                        .orElseThrow();
        run.select(group, true);
        reply =
                s -> {
                    data.accounts.put("u", user);
                    return new RegistryWriteResult(
                            RegistryWriteResult.Status.REJECTED,
                            s.id(),
                            "objectIsLinked",
                            List.of(new DirectoryReference("x:Account", "u")));
                };
        run.start().get();
        assertEquals(1, sent.size());
        var blocker = run.view().rows().getFirst();
        assertFalse(blocker.selected());
        assertEquals(DeletionPlan.Effect.MEMBERSHIP, blocker.step().effect());
        assertEquals("g", blocker.step().key());
        assertEquals("u", blocker.step().id());
        assertTrue(data.accounts.containsKey("u"));
        run.refresh().get();
        run.select(group, true);
        run.start().get();
        assertEquals(1, sent.size(), "A known, unselected blocker must not be retried or altered");
        run.refresh().get();
        reply = this::applied;
        run.select(blocker.step(), true);
        run.start().get();
        assertEquals(2, sent.size());
        assertEquals(DeletionPlan.Effect.MEMBERSHIP, sent.getLast().effect());
        assertTrue(data.accounts.get("u").groups().isEmpty());
        assertTrue(data.accounts.containsKey("g"));

    }

    /**
     * Simulates logout during a pending write and preserves the domain with the write marked unknown.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test
    void logoutDuringAWriteLeavesAnUnknownRowAndPreservesTheRemainingDomain() throws Exception {
        var run = new DomainDeletion(access, events::add);
        run.refresh().get();
        run.selectAll(true);
        reply =
                step -> {
                    var result = applied(step);
                    active = false;
                    return result;
                };
        run.start().get();
        assertEquals(1, sent.size());
        assertTrue(data.domains.containsKey("d"));
        assertTrue(
                run.view().rows().stream()
                        .anyMatch(row -> row.status() == DomainDeletion.Status.UNKNOWN));
        run.detach();
        assertDoesNotThrow(() -> run.start().get());
        assertEquals(1, sent.size());
        active = true;
        run.bind(access);
        run.refresh().get();
        assertEquals(1, sent.size());
        assertTrue(
                run.view().rows().stream()
                        .anyMatch(row -> row.status() == DomainDeletion.Status.DONE));
        assertTrue(
                run.view().rows().stream()
                        .noneMatch(row -> !row.step().domain() && row.selected()));
    }
    /**
     * Resumes after readback confirms an applied write whose acknowledgement was lost.
     *
     * @throws Exception if the asynchronous deletion run cannot complete
     */
    @Test
    void resumesAfterAConfirmedStepAndAnAppliedWriteWithALostReply() throws Exception {
        var inFlight = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        reply = step -> {
            var result = applied(step);
            if (step.effect() != DeletionPlan.Effect.MEMBERSHIP) return result;
            inFlight.countDown();
            try {
                if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("Waiting for cancellation");
            } catch (InterruptedException failure) { throw new AssertionError(failure); }
            return new RegistryWriteResult(RegistryWriteResult.Status.UNKNOWN,step.id(),"outcomeUnknown",List.of());
        };
        var run = new DomainDeletion(access, events::add);
        run.refresh().get(); run.selectAll(true);
        var first=run.start();
        try {
            assertTrue(inFlight.await(3,TimeUnit.SECONDS)); run.cancel();
        } finally { release.countDown(); }
        first.get(3,TimeUnit.SECONDS);
        assertEquals(List.of(DomainDeletion.Status.DONE,DomainDeletion.Status.UNKNOWN,DomainDeletion.Status.OPEN,DomainDeletion.Status.OPEN),
            run.view().rows().stream().map(DomainDeletion.Row::status).toList());
        run.start().get();
        assertEquals(2,sent.size());
        run.refresh().get();
        assertEquals(2,run.view().rows().stream().filter(row->row.status()==DomainDeletion.Status.DONE).count());
        assertEquals(2,sent.size());
        run.selectAll(true); run.start().get();
        assertEquals(List.of(DeletionPlan.Effect.ALIAS,DeletionPlan.Effect.MEMBERSHIP,DeletionPlan.Effect.DESTROY,DeletionPlan.Effect.DESTROY),sent.stream().map(DeletionPlan.Step::effect).toList());
        assertTrue(run.view().rows().stream().allMatch(row->row.status()==DomainDeletion.Status.DONE));
    }
}
