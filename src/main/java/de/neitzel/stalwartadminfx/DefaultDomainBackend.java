package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.core.*;
import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.*;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Performs Stalwart 1.2.1 settings reads and writes on a worker for a single open editor. */
final class DefaultDomainBackend implements DefaultDomainChange.Backend {
    /** Validates ownership before using the authenticated transport. */
    private final ProfileSessions sessions;
    /** Identity under which the editor opened its preview. */
    private final ProfileSessions.Context owner;
    /** Tests whether the editor still accepts results for this operation. */
    private final BooleanSupplier open;
    /** Reads and updates the server's default domain setting. */
    private final StalwartManagement management;
    /** Retrieves the domains available as replacement choices. */
    private final DirectoryCollection<DirectoryDomain> domains;

    /**
     * Captures the authenticated identity and the editor's lifecycle.
     * @param sessions active session guard
     * @param owner context that opened this view
     * @param open whether the editor can still dispatch
     */
    DefaultDomainBackend(
            ProfileSessions sessions, ProfileSessions.Context owner, BooleanSupplier open) {
        this.sessions = sessions;
        this.owner = owner;
        this.open = open;
        management = new StalwartManagement(owner.client(), owner.session(), owner.accountId());
        domains =
                new StalwartDirectory(
                                owner.client(), owner.session(), owner.accountId(), owner.schema())
                        .domains();
    }

    /** {@inheritDoc} */
    @Override
    public boolean allowed() {
        return open.getAsBoolean()
                && sessions.current() == owner
                && owner.schema().qualifiedForWrites()
                && owner.allows("sysSystemSettingsUpdate")
                && owner.allows("sysSystemSettingsGet")
                && owner.allows("sysDomainGet")
                && owner.allows("sysDomainQuery");
    }

    /** {@inheritDoc} */
    @Override
    public String current() {
        var settings =
                sessions.read(owner, c -> management.settings().result().toCompletableFuture())
                        .join();
        if (settings.status() != JmapReadResult.Status.COMPLETE || settings.values().size() != 1)
            throw new IllegalStateException("Cannot read server settings");
        return settings.values().getFirst().defaultDomainId();
    }

    /**
     * Lists eligible domains for the chooser.
     * @return immutable map of enabled IDs to names, in server order
     */
    Map<String, String> choices() {
        if (!owner.allows("sysDomainQuery") || !owner.allows("sysDomainGet")) return Map.of();
        var ids =
                sessions.read(
                                owner,
                                c ->
                                        domains.query(new JmapQuery(128))
                                                .result()
                                                .toCompletableFuture())
                        .join();
        if (ids.status() != JmapReadResult.Status.COMPLETE)
            throw new IllegalStateException("Incomplete domain list");
        var rows =
                sessions.read(owner, c -> domains.get(ids.ids()).result().toCompletableFuture())
                        .join();
        if (rows.status() != JmapReadResult.Status.COMPLETE || !rows.notFound().isEmpty())
            throw new IllegalStateException("Incomplete domain list");
        var names = new LinkedHashMap<String, String>();
        for (var d : rows.objects().values())
            if (Boolean.TRUE.equals(d.enabled()) && d.name() != null) names.put(d.id(), d.name());
        return Collections.unmodifiableMap(names);
    }

    /** {@inheritDoc} */
    @Override
    public boolean active(String id) {
        var row =
                sessions.read(owner, c -> domains.get(List.of(id)).result().toCompletableFuture())
                        .join();
        var selected = row.objects().get(id);
        return row.status() == JmapReadResult.Status.COMPLETE
                && selected != null
                && Boolean.TRUE.equals(selected.enabled());
    }

    /** {@inheritDoc} */
    @Override
    public RegistryWriteResult write(String id) {
        if (!allowed())
            return new RegistryWriteResult(
                    RegistryWriteResult.Status.REFUSED, id, "editorClosed", List.of());
        return sessions.read(
                        owner,
                        c ->
                                new RegistryWriter(
                                                c.client(),
                                                c.session(),
                                                c.accountId(),
                                                c.scopes(),
                                                c.info(),
                                                c.schema())
                                        .defaultDomain(id))
                .join();
    }
}
