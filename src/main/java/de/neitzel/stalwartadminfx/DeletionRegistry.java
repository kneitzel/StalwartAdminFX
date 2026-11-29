package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.management.*;

import java.util.concurrent.*;

/** Identity-checked adapter for Stalwart's domain disposal operations. */
final class DeletionRegistry implements DomainDeletion.Access {
    /** Authenticated transport owner used for guarded registry reads and writes. */
    private final ProfileSessions sessions;
    /** Session that must still match the deletion preview. */
    private final ProfileSessions.Context owner;
    /** Registry identifier of the domain being deleted. */
    private final String domain;
    /** Executes qualified mutations after ownership and rights checks. */
    private final RegistryWriter writer;
    /** Directory refresh in progress, retained so cancellation can stop it. */
    private DirectoryLoad loading;
    /** Active object readback that cancellation can interrupt. */
    private de.neitzel.net.jmap.stalwart.directory.DirectoryRead<?> checking;

    /**
     * Pins reads, effective rights and mutations to one verified generation.
     *
     * @param sessions session lifecycle
     * @param owner exact authenticated context
     * @param domain selected domain ID
     */
    DeletionRegistry(ProfileSessions sessions, ProfileSessions.Context owner, String domain) {
        this.sessions = sessions;
        this.owner = owner;
        this.domain = domain;
        writer =
                new RegistryWriter(
                        owner.client(),
                        owner.session(),
                        owner.accountId(),
                        owner.scopes(),
                        owner.info(),
                        owner.schema());
    }

    /** {@inheritDoc} */
    @Override
    public boolean current() {
        return sessions.current() == owner;
    }

    /** {@inheritDoc} */
    @Override
    public DeletionPlan read() {
        sessions.refreshAccess(owner).join();
        var end = new CompletableFuture<DirectoryLoad.State>();
        var load =
                new DirectoryLoad(
                        sessions,
                        owner,
                        state -> {
                            if (state.done()) end.complete(state);
                        });
        synchronized (this) {
            if (!current()) throw new CancellationException();
            loading = load;
            load.start();
        }
        try {
            return new DeletionPlan(domain, end.join(), owner::allows);
        } finally {
            synchronized (this) {
                if (loading == load) loading = null;
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public DeletionPlan.Observation verify(DeletionPlan.Step step, DeletionPlan plan) {
        if (!current()) throw new CancellationException();
        var directory =
                new de.neitzel.net.jmap.stalwart.directory.StalwartDirectory(
                        owner.client(), owner.session(), owner.accountId(), owner.schema());
        var kind=step.kind();
        if(step.effect()==DeletionPlan.Effect.BLOCKER) {
            kind=switch(step.key()){
                case "x:Domain" -> RegistryWriter.Kind.DOMAIN;
                case "x:Account" -> RegistryWriter.Kind.ACCOUNT;
                case "x:DkimSignature" -> RegistryWriter.Kind.DKIM;
                case "x:MailingList" -> RegistryWriter.Kind.MAILING_LIST;
                default -> null;
            };
            if(kind==null || !owner.allows("sys"+kind.wire().substring(2)+"Get"))return DeletionPlan.Observation.INCONCLUSIVE;
        }
        var collection =
                switch (kind) {
                    case DOMAIN -> directory.domains();
                    case ACCOUNT -> directory.accounts();
                    case DKIM -> directory.dkimSignatures();
                    case MAILING_LIST -> directory.mailingLists();
                    default -> throw new IllegalArgumentException();
                };
        var read = collection.get(java.util.List.of(step.id()));
        synchronized (this) {
            checking = read;
        }
        try {
            var result =
                    sessions.read(owner, ignored -> read.result().toCompletableFuture()).join();
            if(step.effect()==DeletionPlan.Effect.BLOCKER) {
                return result.status()==de.neitzel.net.jmap.core.JmapReadResult.Status.COMPLETE
                        && result.notFound().contains(step.id()) ? DeletionPlan.Observation.ABSENT : DeletionPlan.Observation.INCONCLUSIVE;
            }
            var settings =
                    sessions.read(
                                    owner,
                                    c ->
                                            new StalwartManagement(
                                                            c.client(), c.session(), c.accountId())
                                                    .settings()
                                                    .result()
                                                    .toCompletableFuture())
                            .join();
            if (settings.status() != de.neitzel.net.jmap.core.JmapReadResult.Status.COMPLETE
                    || settings.values().size() != 1) return DeletionPlan.Observation.INCONCLUSIVE;
            String defaultId = settings.values().getFirst().defaultDomainId();
            if (defaultId == null || defaultId.equals(domain))
                return DeletionPlan.Observation.INCONCLUSIVE;
            return plan.verify(step, result);
        } finally {
            synchronized (this) {
                if (checking == read) checking = null;
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public synchronized void stopRead() {
        if (loading != null) loading.cancel();
        if (checking != null) checking.cancel();
    }

    /** {@inheritDoc} */
    @Override
    public CompletableFuture<RegistryWriteResult> write(DeletionPlan.Step s) {
        synchronized (sessions) {
            if (!current() || !s.writable() || !owner.allows(s.permission()))
                throw new CancellationException();
            return switch (s.effect()) {
                case DESTROY -> writer.destroy(s.kind(), s.id());
                case ALIAS -> writer.removeAlias(s.kind(), s.id(), s.variant(), s.key());
                case MEMBERSHIP -> writer.membership(s.id(), s.key(), false);
                default -> throw new IllegalArgumentException("Informational row");
            };
        }
    }
}
