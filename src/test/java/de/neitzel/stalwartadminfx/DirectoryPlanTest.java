package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.net.jmap.stalwart.management.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class DirectoryPlanTest {
    @Test
    void preservesBothChangesAndConfirmsEachOwnerAfterIndependentReadback() {
        var first = new DirectoryPlan.Target(RegistryWriter.Kind.ACCOUNT, "u", "User", "User one");
        var next = new DirectoryPlan.Target(RegistryWriter.Kind.ACCOUNT, "v", "User", "User two");
        var group = DirectoryPlan.Field.MEMBERSHIP;
        var plan = new DirectoryPlan();
        plan.stage(new DirectoryPlan.Change(first, group, "g", false, true));
        plan.stage(new DirectoryPlan.Change(next, group, "g", false, true));
        var confirmed = new HashSet<String>();
        var writes = new ArrayList<String>();
        var gateway =
                new DirectoryPlan.Gateway() {
                    public Object read(DirectoryPlan.Change change, String id) {
                        return confirmed.contains(change.target().id());
                    }

                    public RegistryWriteResult write(DirectoryPlan.Change change) {
                        var id = change.target().id();
                        writes.add(id);
                        if (id.equals("v"))
                            return new RegistryWriteResult(
                                    RegistryWriteResult.Status.REJECTED,
                                    id,
                                    "forbidden",
                                    List.of());
                        confirmed.add(id);
                        return new RegistryWriteResult(
                                RegistryWriteResult.Status.APPLIED, id, null, List.of());
                    }
                };
        plan.apply(gateway);
        assertEquals(List.of("u", "v"), writes);
        assertEquals(
                List.of(DirectoryPlan.Status.VERIFIED, DirectoryPlan.Status.REJECTED),
                plan.lines().stream().map(DirectoryPlan.Line::status).toList());
        assertEquals(true, plan.lines().getLast().change().after());
    }

    @Test
    void conflictRequiresReviewedBaselineAndNewConfirmation() {
        var target = new DirectoryPlan.Target(RegistryWriter.Kind.DOMAIN, "d", "", "Domain");
        var plan = new DirectoryPlan();
        plan.stage(
                new DirectoryPlan.Change(
                        target, DirectoryPlan.Field.NAME, "", "old.test", "proposed.test"));
        var api =
                new DirectoryPlan.Gateway() {
                    int writes;
                    String observed = "changed.test";

                    public Object read(DirectoryPlan.Change change, String id) {
                        return observed;
                    }

                    public RegistryWriteResult write(DirectoryPlan.Change change) {
                        writes++;
                        observed = (String) change.after();
                        return new RegistryWriteResult(
                                RegistryWriteResult.Status.APPLIED, "d", null, List.of());
                    }
                };
        plan.apply(api);
        plan.apply(api);
        assertEquals(0, api.writes);
        assertEquals(DirectoryPlan.Status.CONFLICT, plan.lines().getFirst().status());
        plan.review(api);
        assertEquals(0, api.writes);
        assertEquals("changed.test", plan.lines().getFirst().change().before());
        assertEquals("proposed.test", plan.lines().getFirst().change().after());
        plan.apply(api);
        assertEquals(DirectoryPlan.Status.VERIFIED, plan.lines().getFirst().status());
        assertEquals(1, api.writes);
    }

    @Test
    void lostCreationResponseNeverClaimsMatchingForeignObjectOrSendsAgain() {
        var target = new DirectoryPlan.Target(RegistryWriter.Kind.DOMAIN, null, "", "Domain");
        var plan = new DirectoryPlan();
        var spec = Map.of("name", "proposed.test");
        plan.stage(
                new DirectoryPlan.Change(
                        target, DirectoryPlan.Field.CREATE, "proposed.test", null, spec));
        var api =
                new DirectoryPlan.Gateway() {
                    int writes;

                    public Object read(DirectoryPlan.Change change, String id) {
                        return writes == 0 ? null : spec;
                    }

                    public RegistryWriteResult write(DirectoryPlan.Change change) {
                        writes++;
                        throw new IllegalStateException("lost response");
                    }
                };
        plan.apply(api);
        plan.review(api);
        plan.apply(api);
        assertEquals(DirectoryPlan.Status.UNKNOWN, plan.lines().getFirst().status());
        assertEquals(1, api.writes);
        assertEquals(spec, plan.lines().getFirst().observed());
        assertNull(plan.lines().getFirst().resultId());
    }
}
