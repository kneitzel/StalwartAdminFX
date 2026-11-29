package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.management.RegistryWriteResult;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Serialized, explicitly resumed deletion pass. All snapshots and row selections belong to one
 * domain.
 */
final class DomainDeletion {
    /** Identity-bound operations owned by the active workbench session. */
    interface Access {
        /**
         * Reads the domain and related collections under their active identity.
         *
         * @return a newly read directory and effective permissions
         */
        DeletionPlan read();

        /**
         * Confirms the target against its immediately reread registry owner.
         *
         * @param step effect being reconciled
         * @param plan directory snapshot read in this pass
         * @return confirmed presence or absence, or an inconclusive read
         */
        default DeletionPlan.Observation verify(DeletionPlan.Step step, DeletionPlan plan) {
            return plan.observe(step);
        }

        /** Cancels a pending read while preserving any dispatched write for reconciliation. */
        default void stopRead() {}

        /**
         * Checks the authentication generation used to authorize writes.
         *
         * @return whether this exact authenticated context is still active
         */
        boolean current();

        /**
         * Dispatches one previously checked effect for the current authenticated context.
         *
         * @param step explicitly selected effect
         * @return separately classified per-object outcome
         */
        CompletableFuture<RegistryWriteResult> write(DeletionPlan.Step step);
    }

    /** Visible outcome per effect. */
    enum Status {
        /** Still requires explicit execution. */
        OPEN,
        /** Request sent and currently being checked. */
        SENT,
        /** Confirmed by a fresh directory read. */
        DONE,
        /** Write may have taken effect, but has not been confirmed. */
        UNKNOWN,
        /** Server or local guard rejected the effect. */
        BLOCKED
    }

    /**
     * One presentation row.
     *
     * @param step qualified action
     * @param status confirmed progress
     * @param selected selected for the next pass
     * @param markable can be individually selected
     */
    record Row(DeletionPlan.Step step, Status status, boolean selected, boolean markable) {}

    /**
     * Immutable visible state.
     *
     * @param rows action rows in dependency order
     * @param busy whether a read or pass is active
     * @param needsRead whether resumption requires a new preview
     * @param reason localization key identifying the terminal or running condition
     */
    record View(List<Row> rows, boolean busy, boolean needsRead, String reason) {}

    /** Session-bound capability used for preview, mutation and readback. */
    private Access access;
    /** Publishes immutable progress snapshots to the window. */
    private final Consumer<View> update;
    /** Last known outcome for each proposed effect. */
    private final Map<DeletionPlan.Step, Status> status = new LinkedHashMap<>();
    /** Prerequisite effects indexed by the step they guard. */
    private final Map<DeletionPlan.Step, Set<DeletionPlan.Step>> dependencies = new HashMap<>();
    /** Unconfirmed effects awaiting reconciliation with a fresh server read. */
    private final Map<DeletionPlan.Step, DeletionPlan.Step> unresolved = new LinkedHashMap<>();
    /** Effects explicitly enabled for the next deletion pass. */
    private final Set<DeletionPlan.Step> selected = new LinkedHashSet<>();
    /** Stable display and execution order across progress updates. */
    private final List<DeletionPlan.Step> order = new ArrayList<>();
    /** Most recent server-backed deletion preview. */
    private DeletionPlan last;
    /** Whether a preview or deletion pass is in progress. */
    private boolean busy;
    /** Whether the operator requested interruption of the current pass. */
    private boolean stopped;
    /** Whether the server must be read before allowing another pass. */
    private boolean needsRead = true;
    /** Translation key explaining the latest workflow decision. */
    private String reason = "del.preview";
    /** Revision used to ignore callbacks from superseded work. */
    private long generation;

    /**
     * Retains progress for one domain, profile and authenticated identity.
     *
     * @param access current session's guarded transport
     * @param update receives immutable state on the thread changing the model
     */
    DomainDeletion(Access access, Consumer<View> update) {
        this.access = access;
        this.update = update;
    }

    /**
     * Reopens a retained plan after authentication in the same namespace.
     *
     * @param next new verified context for this same profile and identity
     */
    synchronized void bind(Access next) {
        cancel();
        access = next;
    }

    /**
     * Copies status and selection into an immutable UI snapshot.
     *
     * @return current ordered progress without mutable collection references
     */
    synchronized View view() {
        var rows = new ArrayList<Row>();
        for (var step : order) {
            var st = status.get(step);
            boolean mark =
                    !busy
                            && !needsRead
                            && last != null
                            && !last.protectedDomain()
                            && last.allowed(step)
                            && !step.domain()
                            && st == Status.OPEN;
            rows.add(new Row(step, st, step.domain() || selected.contains(step), mark));
        }
        return new View(List.copyOf(rows), busy, needsRead, reason);
    }

    /**
     * Changes one operator selection when it is editable.
     *
     * @param step displayed action
     * @param value requested selection state
     */
    synchronized void select(DeletionPlan.Step step, boolean value) {
        if (view().rows().stream().anyMatch(r -> r.step().equals(step) && r.markable())) {
            if (value) selected.add(step);
            else selected.remove(step);
            publish();
        }
    }

    /**
     * Changes the selection of all editable effects.
     *
     * @param value selects or clears all currently selectable effects
     */
    synchronized void selectAll(boolean value) {
        for (var r : view().rows())
            if (r.markable()) {
                if (value) selected.add(r.step());
                else selected.remove(r.step());
            }
        publish();
    }

    /** Stops dispatch before the next write. An already sent request must be reconciled. */
    synchronized void cancel() {
        if (access != null) access.stopRead();
        stopped = true;
        generation++;
        needsRead = true;
        reason = "del.stopped";
        status.replaceAll((s, v) -> v == Status.SENT ? Status.UNKNOWN : v);
        selected.clear();
        publish();
    }

    /** Drops the session and its directory snapshot after preserving individual row outcomes. */
    synchronized void detach() {
        cancel();
        access = null;
        last = null;
    }

    /**
     * Reloads the operator preview and reconciles earlier uncertain writes.
     *
     * @return completion of the freshly read, non-writing preview
     */
    synchronized CompletableFuture<Void> refresh() {
        return launch(false);
    }

    /**
     * Starts a single pass through the explicitly selected effects.
     *
     * @return completion of one explicitly started pass; repeated starts cannot join or repeat the
     *     writes
     */
    synchronized CompletableFuture<Void> start() {
        return launch(true);
    }

    /**
     * Reserves the domain run before starting a background read or write.
     *
     * @param write whether to execute the user's frozen selection
     * @return completion of this pass or a completed future when it cannot start
     */
    private CompletableFuture<Void> launch(boolean write) {
        if (busy
                || access == null
                || !access.current()
                || write && (needsRead || last == null || last.protectedDomain()))
            return CompletableFuture.completedFuture(null);
        stopped = false;
        busy = true;
        long ticket = ++generation;
        var active = access;
        reason = write ? "del.running" : "del.reading";
        publish();
        var result = new CompletableFuture<Void>();
        Thread.startVirtualThread(
                () -> {
                    try {
                        if (write) pass(active, ticket);
                        else {
                            var fresh = active.read();
                            List<DeletionPlan.Step> uncertain;
                            synchronized (this) {
                                check(active, ticket);
                                uncertain =
                                        order.stream()
                                                .filter(step -> status.get(step) == Status.UNKNOWN || unresolved.containsKey(step))
                                                .toList();
                            }
                            var verified =
                                    new HashMap<DeletionPlan.Step, DeletionPlan.Observation>();
                            for (var step : uncertain) {
                                synchronized (this) {
                                    check(active, ticket);
                                }
                                verified.put(step, active.verify(step, fresh));
                            }
                            synchronized (this) {
                                check(active, ticket);
                                merge(fresh, verified);
                                needsRead = false;
                                reason = fresh.protectedDomain() ? "del.protected" : "del.ready";
                            }
                        }
                    } catch (RuntimeException e) {
                        synchronized (this) {
                            if (generation == ticket) {
                                needsRead = true;
                                reason = active.current() ? "del.failed" : "del.stopped";
                                status.replaceAll((s, v) -> v == Status.SENT ? Status.UNKNOWN : v);
                                selected.clear();
                            }
                        }
                    } finally {
                        synchronized (this) {
                            busy = false;
                            publish();
                        }
                        result.complete(null);
                    }
                });
        return result;
    }

    /**
     * Reconciles an explicit preview, retaining evidence for earlier dispatched steps.
     *
     * @param fresh new directory snapshot
     * @param verified direct Get observations for previously inconclusive writes
     */
    private void merge(
            DeletionPlan fresh, Map<DeletionPlan.Step, DeletionPlan.Observation> verified) {
        last = fresh;
        selected.clear();
        for (var entry : Map.copyOf(unresolved).entrySet()) {
            var blocked = entry.getKey();
            var cause = entry.getValue();
            if (blocked.key().equals("unresolved")) continue;
            var link =
                    new de.neitzel.net.jmap.stalwart.directory.DirectoryReference(
                            blocked.key(), blocked.id());
            var resolved = verified.get(blocked) == DeletionPlan.Observation.ABSENT
                    ? List.<DeletionPlan.Step>of() : fresh.links(link, cause);
            if (resolved.stream().allMatch(DeletionPlan.Step::writable)) {
                order.remove(blocked);
                status.remove(blocked);
                unresolved.remove(blocked);
                var required = dependencies.get(cause);
                if (required != null) {
                    required.remove(blocked);
                    required.addAll(resolved);
                }
                for (var step : resolved) {
                    order.remove(step);
                    status.putIfAbsent(step, Status.OPEN);
                }
                order.addAll(0, resolved);
            }
        }
        for (var s : List.copyOf(order)) {
            var st = status.get(s);
            if (!s.writable()) {
                if (s.effect()==DeletionPlan.Effect.BLOCKER && !unresolved.containsKey(s)
                        && fresh.completeRelations() && !fresh.steps().contains(s)) {
                    order.remove(s);
                    status.remove(s);
                }
                continue;
            }
            if (st == Status.DONE) {
                if (fresh.steps().contains(s)) status.put(s, Status.OPEN);
                continue;
            }
            var observed =
                    st == Status.UNKNOWN
                            ? verified.getOrDefault(s, DeletionPlan.Observation.INCONCLUSIVE)
                            : fresh.observe(s);
            if (observed == DeletionPlan.Observation.ABSENT) status.put(s, Status.DONE);
            else if (observed == DeletionPlan.Observation.PRESENT) status.put(s, Status.OPEN);
            else status.put(s, st == Status.UNKNOWN ? Status.UNKNOWN : Status.BLOCKED);
        }
        for (var s : fresh.steps())
            if (!status.containsKey(s)) {
                order.add(s);
                status.put(s, Status.OPEN);
            }
        order.sort(Comparator.comparing(DeletionPlan.Step::domain));
    }

    /**
     * Dispatches at most the choices captured at the start of this pass.
     *
     * @param active access belonging to this run's verified session
     * @param ticket run generation invalidated by cancellation or a new login
     */
    private void pass(Access active, long ticket) {
        List<DeletionPlan.Step> pending;
        synchronized (this) {
            pending =
                    order.stream()
                            .filter(
                                    s ->
                                            s.writable()
                                                    && (selected.contains(s) || s.domain())
                                                    && status.get(s) == Status.OPEN)
                            .toList();
        }
        for (var step : pending) {
            synchronized (this) {
                check(active, ticket);
            }
            var before = active.read();
            var beforeObservation = active.verify(step, before);
            CompletableFuture<RegistryWriteResult> flight;
            synchronized (this) {
                check(active, ticket);
                last = before;
                if (before.protectedDomain()) {
                    halt("del.protected");
                    return;
                }
                if (!before.allowed(step)) {
                    status.put(step, Status.BLOCKED);
                    halt("del.permission");
                    return;
                }
                if (before.steps().stream()
                        .anyMatch(s -> s.writable() && status.get(s) == Status.DONE)) {
                    merge(before, Map.of());
                    halt("del.changed");
                    return;
                }
                if (dependencies.getOrDefault(step, Set.of()).stream()
                        .anyMatch(s -> status.get(s) != Status.DONE)) {
                    halt("del.dependencies");
                    return;
                }
                if (!before.steps().stream()
                        .filter(s -> s.writable() || s.effect() == DeletionPlan.Effect.BLOCKER)
                        .allMatch(status::containsKey)) {
                    merge(before, Map.of());
                    halt("del.changed");
                    return;
                }
                if (step.domain()
                        && (!before.completeRelations()
                                || order.stream()
                                        .anyMatch(
                                                s ->
                                                        !s.domain()
                                                                && s.effect()
                                                                        != DeletionPlan.Effect.TASK
                                                                && status.get(s) != Status.DONE))) {
                    halt("del.dependencies");
                    return;
                }
                var observed = beforeObservation;
                if (observed == DeletionPlan.Observation.ABSENT) {
                    status.put(step, Status.DONE);
                    publish();
                    continue;
                }
                if (observed != DeletionPlan.Observation.PRESENT) {
                    status.put(step, Status.BLOCKED);
                    halt("del.changed");
                    return;
                }
                status.put(step, Status.SENT);
                publish();
                flight = active.write(step);
            }
            var reply = flight.join();
            synchronized (this) {
                check(active, ticket);
                if (reply.status() == RegistryWriteResult.Status.UNKNOWN) {
                    status.put(step, Status.UNKNOWN);
                    halt("del.uncertain");
                    return;
                }
                if (reply.status() != RegistryWriteResult.Status.APPLIED) {
                    status.put(step, Status.BLOCKED);
                    if (!"objectIsLinked".equals(reply.code())) {
                        halt("del.rejected");
                        return;
                    }
                }
            }
            var after = active.read();
            var confirmed =
                    reply.status() == RegistryWriteResult.Status.APPLIED
                            ? active.verify(step, after)
                            : DeletionPlan.Observation.INCONCLUSIVE;
            synchronized (this) {
                check(active, ticket);
                last = after;
                if (reply.status() != RegistryWriteResult.Status.APPLIED) {
                    var links = new LinkedHashSet<DeletionPlan.Step>();
                    for (var link : reply.links()) links.addAll(after.links(link, step));
                    if (links.isEmpty())
                        links.add(
                                new DeletionPlan.Step(
                                        DeletionPlan.Effect.BLOCKER,
                                        null,
                                        step.id(),
                                        "unresolved",
                                        step.ownerDomain(),
                                        "",
                                        step.label()));
                    dependencies.put(step, new LinkedHashSet<>(links));
                    for (var linked : links) {
                        order.remove(linked);
                        selected.remove(linked);
                        status.put(linked, Status.OPEN);
                        if (linked.effect() == DeletionPlan.Effect.BLOCKER)
                            unresolved.put(linked, step);
                    }
                    order.addAll(0, links);
                    halt("del.linked");
                    return;
                }
                if (confirmed != DeletionPlan.Observation.ABSENT) {
                    status.put(step, Status.UNKNOWN);
                    halt("del.uncertain");
                    return;
                }
                status.put(step, Status.DONE);
                selected.remove(step);
                publish();
            }
        }
        synchronized (this) {
            check(active, ticket);
            reason = "del.finished";
            needsRead = true;
            selected.clear();
        }
    }

    /**
     * Records a stop requiring another read and a new selection.
     *
     * @param why localized reason for the stop
     */
    private void halt(String why) {
        reason = why;
        needsRead = true;
        selected.clear();
        publish();
    }

    /**
     * Verifies the run token before crossing an identity or transport boundary.
     *
     * @param active operation's originating session
     * @param ticket generation that started the operation
     * @throws CancellationException when stopped or signed out
     */
    private void check(Access active, long ticket) {
        if (stopped || generation != ticket || !active.current()) throw new CancellationException();
    }

    /** Publishes a stable snapshot, preserving model transitions in dispatch order. */
    private void publish() {
        update.accept(view());
    }
}
