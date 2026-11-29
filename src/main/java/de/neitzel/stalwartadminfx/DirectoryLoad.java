package de.neitzel.stalwartadminfx;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import de.neitzel.net.jmap.core.JmapQuery;
import de.neitzel.net.jmap.core.JmapReadResult.Status;
import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Loads one global directory index from independently authorized sources for an authenticated
 * identity.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class DirectoryLoad {
    /**
     * Progress and coverage published to the FX thread with an immutable index.
     *
     * @param index confirmed data from completed sources
     * @param source source translation key
     * @param loaded number of fetched IDs in this source
     * @param total number of queried IDs or -1 before the query finishes
     * @param issues source keys with localized coverage reasons
     * @param revisions last verified per-collection Get states, when supplied by this server
     * @param done whether the scan has ended
     * @param cancelled whether the operator stopped the scan
     * @param observedAt instant this progress was observed
     */
    record State(
            DirectoryIndex index,
            String source,
            int loaded,
            int total,
            Map<String, String> issues,
            Map<String, String> revisions,
            boolean done,
            boolean cancelled,
            java.time.Instant observedAt) {}

    /** Provides registry access while the captured identity remains active. */
    private final ProfileSessions sessions;
    /** Identity whose rights determine the contents of this load. */
    private final ProfileSessions.Context owner;
    /** Receives progress and complete or partial directory snapshots. */
    private final Consumer<State> update;
    /** Accumulated registry objects used to build the directory index. */
    private final DirectoryIndex.Data data = new DirectoryIndex.Data();
    /** Per-source reasons why the directory snapshot is incomplete. */
    private final Map<String, String> issues = new LinkedHashMap<>();
    /** Per-source state tokens retained for guarded operations. */
    private final Map<String, String> revisions = new LinkedHashMap<>();
    /** Most recently published lookup over the accumulated objects. */
    private DirectoryIndex index = new DirectoryIndex(data);
    /** Whether subsequent callbacks must stop advancing the load. */
    private volatile boolean cancelled;
    /** Cancellation hook for the currently active registry read. */
    private Runnable active;
    /** Registry source currently reported in progress updates. */
    private String source;
    /** Number of objects reported as loaded for the active source. */
    private int loaded;
    /** Total objects reported for the active source. */
    private int total;

    /** Starts one sequential scan on a virtual thread. */
    void start() {
        Thread.startVirtualThread(this::run);
    }

    /** Cancels the current transport and retains all confirmed chunks. */
    synchronized void cancel() {
        cancelled = true;
        if (active != null) active.run();
    }

    /**
     * Collects each authorized source and publishes a terminal snapshot even after cancellation.
     */
    private void run() {
        try {
            data.queueAllowed =
                    owner.allows("sysQueuedMessageQuery") && owner.allows("sysQueuedMessageGet");
            var directory =
                    new StalwartDirectory(
                            owner.client(), owner.session(), owner.accountId(), owner.schema());
            var management =
                    new StalwartManagement(owner.client(), owner.session(), owner.accountId());
            source("DOMAIN", () -> collect(directory.domains(), "Domain", data.domains));
            source("ACCOUNT", () -> collect(directory.accounts(), "Account", data.accounts));
            source("LIST", () -> collect(directory.mailingLists(), "MailingList", data.lists));
            source(
                    "DKIM",
                    () -> collect(directory.dkimSignatures(), "DkimSignature", data.signatures));
            source(
                    "settings",
                    () -> {
                        if (!allows("sysSystemSettingsGet")) return;
                        var request = management.settings();
                        var result = await(request.result(), request::cancel);
                        outcome(result.status(), result.errorType());
                        if (!result.values().isEmpty()) {
                            data.defaultDomain = result.values().getFirst().defaultDomainId();
                            data.settingsKnown = data.defaultDomain != null;
                        } else issues.putIfAbsent(source, "dir.missing");
                    });
            source(
                    "TASK",
                    () -> {
                        if (!allows("sysTaskQuery", "sysTaskGet")) return;
                        var request = management.queryTasks(new JmapQuery(128));
                        var ids = await(request.result(), request::cancel);
                        outcome(ids.status(), ids.errorType());
                        total = ids.values().size();
                        for (int offset = 0; offset < total && !cancelled; offset += 128) {
                            var get =
                                    management.tasks(
                                            ids.values()
                                                    .subList(
                                                            offset, Math.min(offset + 128, total)));
                            var records = await(get.result(), get::cancel);
                            for (var t : records.values())
                                if (t.domainId() != null) data.tasks.put(t.id(), t);
                            if (!records.notFound().isEmpty())
                                issues.putIfAbsent(source, "dir.missing");
                            outcome(records.status(), records.errorType());
                            loaded += records.values().size();
                            publish(false);
                            if (records.status() != Status.COMPLETE) break;
                        }
                    });
        } catch (RuntimeException ex) {
            if (!cancelled) issues.put("DIRECTORY", "dir.failed");
        } finally {
            index = new DirectoryIndex(data);
            publish(true);
        }
    }

    /**
     * Runs one independently observable read and preserves its confirmed objects.
     *
     * @param name source translation key
     * @param operation read for this source
     */
    private void source(String name, Runnable operation) {
        if (cancelled) return;
        source = name;
        loaded = 0;
        total = -1;
        publish(false);
        try {
            operation.run();
        } catch (RuntimeException failure) {
            if (!cancelled) issues.put(source, "dir.failed");
        }
        index = new DirectoryIndex(data);
        publish(false);
    }

    /**
     * Checks effective account rights before starting a source.
     *
     * @param permissions all required permissions
     * @return true if every permission is available
     */
    private boolean allows(String... permissions) {
        for (String p : permissions)
            if (!owner.allows(p)) {
                issues.put(source, "dir.denied");
                return false;
            }
        return true;
    }

    /**
     * Collects a paged ID scan and projected object chunks at a consistent Get revision.
     *
     * @param <T> projected record type
     * @param collection bound registry reader
     * @param prefix permission prefix suffix after sys
     * @param target destination for confirmed objects
     */
    private <T> void collect(
            DirectoryCollection<T> collection, String prefix, Map<String, T> target) {
        if (!allows("sys" + prefix + "Query", "sys" + prefix + "Get")) return;
        var query = collection.query(new JmapQuery(128));
        var scan = await(query.result(), query::cancel);
        outcome(scan.status(), scan.errorType());
        total = scan.ids().size();
        publish(false);
        String revision = null;
        boolean first = true;
        for (int offset = 0; offset < total && !cancelled; offset += 128) {
            var get = collection.get(scan.ids().subList(offset, Math.min(total, offset + 128)));
            var result = await(get.result(), get::cancel);
            if (!first && !Objects.equals(revision, result.state())) {
                issues.put(source, "dir.changed");
                break;
            }
            revision = result.state();
            if (revision != null) revisions.put(source, revision);
            first = false;
            target.putAll(result.objects());
            if (!result.notFound().isEmpty()) issues.putIfAbsent(source, "dir.missing");
            if (result.objects().values().stream().anyMatch(this::missingFields))
                issues.putIfAbsent(source, "dir.fields");
            outcome(result.status(), result.errorType());
            loaded += result.ids().size();
            publish(false);
            if (result.status() != Status.COMPLETE) break;
        }
    }

    /**
     * Detects fields required for a complete global address index.
     *
     * @param value projected directory record
     * @return true when required data is unavailable
     */
    private boolean missingFields(Object value) {
        return switch (value) {
            case DirectoryDomain d ->
                    d.aliases() == null || d.enabled() == null || d.name() == null;
            case DirectoryAccount a ->
                    missingAliases(a.aliases())
                            || a.name() == null
                            || a.variant() == null
                            || missingDomain(a.domain())
                            || ("User".equals(a.variant()) && a.groups() == null)
                            || ("Resource".equals(a.variant())
                                    && (a.kind() == null || a.delegates() == null));
            case MailingList l ->
                    missingAliases(l.aliases())
                            || l.name() == null
                            || l.recipients() == null
                            || missingDomain(l.domain());
            case DkimSignature k ->
                    missingDomain(k.domain())
                            || k.selector() == null
                            || k.algorithm() == null
                            || k.stage() == null
                            || k.createdAt() == null;
            default -> false;
        };
    }

    /**
     * Resolves a registry reference against the domains read for this identity.
     *
     * @param reference target domain from an account, list, alias or signing key
     * @return whether the target's DNS name is unavailable for address resolution
     */
    private boolean missingDomain(DirectoryReference reference) {
        var domain = reference == null ? null : data.domains.get(reference.id());
        return domain == null || domain.name() == null;
    }

    /**
     * Checks the required address components and activation of every embedded registry alias. A
     * present empty map is a confirmed absence of aliases.
     *
     * @param aliases aliases supplied by one account or mailing list, or null when unavailable
     * @return whether at least one required projection field was unavailable
     */
    private boolean missingAliases(Map<String, EmailAlias> aliases) {
        return aliases == null
                || aliases.values().stream()
                        .anyMatch(
                                alias ->
                                        alias.name() == null
                                                || missingDomain(alias.domain())
                                                || alias.enabled() == null);
    }

    /**
     * Translates an incomplete protocol outcome into a non-secret coverage reason.
     *
     * @param status terminal page status
     * @param error optional method error identifier
     */
    private void outcome(Status status, String error) {
        if (status == Status.COMPLETE) return;
        issues.put(
                source,
                switch (status) {
                    case STATE_CHANGED -> "dir.changed";
                    case NO_PROGRESS -> "dir.stalled";
                    case CANCELLED -> "dir.cancelled";
                    default -> "forbidden".equals(error) ? "dir.denied" : "dir.failed";
                });
    }

    /**
     * Registers the active operation for cancellation and waits on the worker thread.
     *
     * @param <T> result type
     * @param stage owning read completion
     * @param stop transport cancellation hook
     * @return confirmed result of the current identity
     */
    private <T> T await(CompletionStage<T> stage, Runnable stop) {
        synchronized (this) {
            active = stop;
            if (cancelled) stop.run();
        }
        try {
            return sessions.read(owner, unused -> stage.toCompletableFuture()).join();
        } finally {
            synchronized (this) {
                active = null;
            }
        }
    }

    /**
     * Publishes an immutable snapshot of source progress.
     *
     * @param done whether the scan has reached its terminal state
     */
    private void publish(boolean done) {
        update.accept(
                new State(
                        index,
                        source,
                        loaded,
                        total,
                        Map.copyOf(issues),
                        Map.copyOf(revisions),
                        done,
                        cancelled,
                        java.time.Instant.now()));
    }
}
