package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.RegistryWriter.Kind;

import java.util.*;
import java.util.function.Predicate;

/** A freshly read domain-deletion preview for a single administrative account. */
final class DeletionPlan {
    /** Exact effect that an operator may authorize. */
    enum Effect {
        /** Remove one stored alias on a surviving foreign owner. */
        ALIAS,
        /** Remove a single user's reference to a group. */
        MEMBERSHIP,
        /** Destroy an object whose primary domain is the chosen domain, or that domain itself. */
        DESTROY,
        /** Display an immutable task reference. */
        TASK,
        /** Display an unresolved dependency which cannot be selected. */
        BLOCKER
    }

    /** Fresh observation used before dispatch and when reconciling a write. */
    enum Observation {
        /** The target and its approved effect still match. */
        PRESENT,
        /** A completed source confirms the requested effect. */
        ABSENT,
        /** The source is incomplete, the owner moved, or the same key now means something else. */
        INCONCLUSIVE
    }

    /**
     * A single explicitly described effect. Equality includes the observed ownership and caption.
     *
     * @param effect exact operator action
     * @param kind registry owner kind, null for information
     * @param id target or owner wire ID
     * @param key original alias key, group ID or empty string
     * @param ownerDomain observed primary domain of the target or owner
     * @param variant observed account discriminator, empty otherwise
     * @param label visible object and relationship identifiers
     */
    record Step(
            Effect effect,
            Kind kind,
            String id,
            String key,
            String ownerDomain,
            String variant,
            String label) {
        /**
         * Distinguishes mutations from informational rows.
         *
         * @return whether this row represents an authorized category of writes
         */
        boolean writable() {
            return effect != Effect.TASK && effect != Effect.BLOCKER;
        }

        /**
         * Recognizes the final domain destruction.
         *
         * @return whether this is the mandatory final domain step
         */
        boolean domain() {
            return effect == Effect.DESTROY && kind == Kind.DOMAIN;
        }

        /**
         * Looks up the right needed on the object that will actually change.
         *
         * @return effective Stalwart permission required to execute this effect
         */
        String permission() {
            if (!writable()) return "";
            return "sys"
                    + kind.wire().substring(2)
                    + (effect == Effect.DESTROY ? "Destroy" : "Update");
        }
    }

    /** Registry ID of the domain under review. */
    private final String domain;
    /** Directory load state used to assess completeness and revision guards. */
    private final DirectoryLoad.State snapshot;
    /** Lookup of objects and relationships captured for this preview. */
    private final DirectoryIndex index;
    /** Checks effective permissions for the proposed registry operations. */
    private final Predicate<String> rights;
    /** Dependency-ordered effects visible in the preview. */
    private final List<Step> steps;
    /** Whether the domain is protected against deletion. */
    private final boolean protectedDomain;

    /**
     * Collects foreign relationships before the owned objects they reference, with the domain last.
     *
     * @param domain selected wire domain ID
     * @param snapshot directory read for the active session
     * @param rights effective permission predicate of this identity
     */
    DeletionPlan(String domain, DirectoryLoad.State snapshot, Predicate<String> rights) {
        this.domain = domain;
        this.snapshot = snapshot;
        this.index = snapshot.index();
        this.rights = rights;
        var domainRow = index.row("d:" + domain);
        protectedDomain =
                !snapshot.done() || snapshot.cancelled() || !index.permitsDomainDeletion(domain);
        var foreign = new ArrayList<Step>();
        var memberships = new ArrayList<Step>();
        var objects = new ArrayList<Step>();
        var groups = new ArrayList<Step>();
        for (var row : index.rows()) {
            if (row.record() instanceof EmailAlias a && domain.equals(row.domain())) {
                var owner = index.row(row.owner());
                if (owner != null && owner.domain() != null && !domain.equals(owner.domain())) {
                    Kind kind =
                            owner.record() instanceof MailingList
                                    ? Kind.MAILING_LIST
                                    : Kind.ACCOUNT;
                    String variant =
                            owner.record() instanceof DirectoryAccount account
                                    ? account.variant()
                                    : "";
                    if ((owner.record() instanceof DirectoryAccount && !known(variant))
                            || a.name()==null || a.enabled()==null) {
                        var locked=blocker(kind.wire(),a.owner().id());
                        if (!foreign.contains(locked)) foreign.add(locked);
                        continue;
                    }
                    if (a.name() != null && a.enabled() != null)
                        foreign.add(
                                new Step(
                                        Effect.ALIAS,
                                        kind,
                                        a.owner().id(),
                                        a.key(),
                                        owner.domain(),
                                        variant,
                                        row.label()
                                                + " · "
                                                + owner.label()
                                                + " ["
                                                + a.owner().id()
                                                + "/"
                                                + a.key()
                                                + "]"));
                }
            }
            if (row.record() instanceof DirectoryAccount member
                    && "User".equals(member.variant())
                    && member.groups() != null) {
                for (var group : member.groups()) {
                    var target = index.row("a:" + group.id());
                    if (target != null
                            && target.kind() == DirectoryIndex.Kind.GROUP
                            && domain.equals(target.domain()))
                        memberships.add(
                                new Step(
                                        Effect.MEMBERSHIP,
                                        Kind.ACCOUNT,
                                        member.id(),
                                        group.id(),
                                        row.domain(),
                                        "User",
                                        row.label()
                                                + " ["
                                                + member.id()
                                                + "] → "
                                                + target.label()
                                                + " ["
                                                + group.id()
                                                + "]"));
                }
            }
            if (!domain.equals(row.domain())) continue;
            switch (row.record()) {
                case DirectoryAccount a -> {
                    if (known(a.variant()))
                        (row.kind() == DirectoryIndex.Kind.GROUP ? groups : objects)
                                .add(destroy(Kind.ACCOUNT, a.id(), a.variant(), row));
                    else objects.add(blocker("x:Account", a.id()));
                }
                case MailingList l -> objects.add(destroy(Kind.MAILING_LIST, l.id(), "", row));
                case DkimSignature d -> objects.add(destroy(Kind.DKIM, d.id(), "", row));
                case de.neitzel.net.jmap.stalwart.management.Task t ->
                        objects.add(
                                new Step(
                                        Effect.TASK,
                                        null,
                                        t.id(),
                                        "",
                                        domain,
                                        "",
                                        row.label() + " [" + t.id() + "]"));
                case null, default -> {}
            }
        }
        foreign.addAll(memberships);
        foreign.addAll(objects);
        foreign.addAll(groups);
        if (domainRow != null) foreign.add(destroy(Kind.DOMAIN, domain, "", domainRow));
        steps = List.copyOf(foreign);
    }

    /**
     * Lists the proposed effects and the informational tasks.
     *
     * @return all visible effects in dependency order
     */
    List<Step> steps() {
        return steps;
    }

    /**
     * Checks the authenticated snapshot for protection of the default domain.
     *
     * @return true when the default domain is protected or its status cannot be verified
     */
    boolean protectedDomain() {
        return protectedDomain;
    }

    /**
     * Verifies the current grant for this row.
     *
     * @param s candidate effect
     * @return whether the current grant allows its mutation
     */
    boolean allowed(Step s) {
        return s.writable() && rights.test(s.permission());
    }

    /**
     * Checks the exact target against the current index. A missing owner does not confirm removal
     * of an individual relationship whose owner was expected to survive.
     *
     * @param step previously previewed action
     * @return verification of its pending or completed effect
     */
    Observation observe(Step step) {
        String source =
                switch (step.kind()) {
                    case ACCOUNT -> "ACCOUNT";
                    case MAILING_LIST -> "LIST";
                    case DOMAIN -> "DOMAIN";
                    case DKIM -> "DKIM";
                    default -> "";
                };
        if (!snapshot.done() || snapshot.cancelled() || snapshot.issues().containsKey("DIRECTORY"))
            return Observation.INCONCLUSIVE;
        var issue = snapshot.issues().get(source);
        if (issue != null && !"dir.fields".equals(issue)) return Observation.INCONCLUSIVE;
        if (steps.contains(step)) return Observation.PRESENT;
        String prefix =
                switch (step.kind()) {
                    case ACCOUNT -> "a:";
                    case MAILING_LIST -> "l:";
                    case DOMAIN -> "d:";
                    case DKIM -> "k:";
                    default -> "";
                };
        var owner = index.row(prefix + step.id());
        if (step.effect() == Effect.DESTROY)
            return owner == null ? Observation.ABSENT : Observation.INCONCLUSIVE;
        if (owner == null || !Objects.equals(step.ownerDomain(), owner.domain()))
            return Observation.INCONCLUSIVE;
        if (step.effect() == Effect.ALIAS) {
            Map<String, EmailAlias> aliases =
                    switch (owner.record()) {
                        case DirectoryAccount a when Objects.equals(step.variant(), a.variant()) ->
                                a.aliases();
                        case MailingList l -> l.aliases();
                        default -> null;
                    };
            if (aliases != null && !aliases.containsKey(step.key())) return Observation.ABSENT;
        } else if (step.effect() == Effect.MEMBERSHIP
                && owner.record() instanceof DirectoryAccount a
                && "User".equals(a.variant())
                && a.groups() != null
                && a.groups().stream().noneMatch(g -> g.id().equals(step.key())))
            return Observation.ABSENT;
        return Observation.INCONCLUSIVE;
    }

    /**
     * Compares a targeted Get with the directory preview, including the optional collection state.
     * Missing relationships can only be confirmed on the surviving, unchanged owner.
     *
     * @param step targeted destruction or relationship
     * @param result direct Get for its owner
     * @return whether the ID or owner projection agrees with the current directory scan
     */
    Observation verify(Step step, DirectoryResult<?> result) {
        String source =
                switch (step.kind()) {
                    case ACCOUNT -> "ACCOUNT";
                    case MAILING_LIST -> "LIST";
                    case DOMAIN -> "DOMAIN";
                    case DKIM -> "DKIM";
                    default -> "";
                };
        if (result.status() != de.neitzel.net.jmap.core.JmapReadResult.Status.COMPLETE
                || !Objects.equals(snapshot.revisions().get(source), result.state())
                        && snapshot.revisions().containsKey(source))
            return Observation.INCONCLUSIVE;
        var observed = observe(step);
        if (result.notFound().contains(step.id()))
            return step.effect() == Effect.DESTROY && observed == Observation.ABSENT
                    ? Observation.ABSENT
                    : Observation.INCONCLUSIVE;
        String prefix =
                switch (step.kind()) {
                    case ACCOUNT -> "a:";
                    case MAILING_LIST -> "l:";
                    case DOMAIN -> "d:";
                    case DKIM -> "k:";
                    default -> "";
                };
        var owner = index.row(prefix + step.id());
        return owner != null && owner.record().equals(result.objects().get(step.id()))
                ? observed
                : Observation.INCONCLUSIVE;
    }

    /**
     * Determines whether the full sets capable of owning dependencies were visible to this
     * identity. Optional display metadata and task visibility do not hide a relation.
     *
     * @return whether the final domain step can be considered
     */
    boolean completeRelations() {
        for (String source :
                List.of("ACCOUNT", "LIST", "DKIM", "DOMAIN", "settings", "DIRECTORY")) {
            var issue = snapshot.issues().get(source);
            if (issue != null && !issue.equals("dir.fields")) return false;
        }
        for (var row : index.rows()) {
            switch (row.record()) {
                case DirectoryAccount a -> {
                    if (a.domain() == null
                            || a.variant() == null
                            || a.name() == null
                            || !completeAliases(a.aliases())
                            || ("User".equals(a.variant()) && a.groups() == null)) return false;
                }
                case MailingList l -> {
                    if (l.domain() == null || l.name() == null || !completeAliases(l.aliases()))
                        return false;
                }
                case DkimSignature k -> {
                    if (k.domain() == null || k.selector() == null) return false;
                }
                case null, default -> {}
            }
        }
        return true;
    }

    /**
     * Checks whether every stored alias has a resolvable address and activation.
     *
     * @param aliases original alias entries by key
     * @return whether every domain and local name is known
     */
    private static boolean completeAliases(Map<String, EmailAlias> aliases) {
        return aliases != null
                && aliases.values().stream()
                        .allMatch(
                                a -> a.domain() != null && a.name() != null && a.enabled() != null);
    }

    /**
     * Resolves a server link only to actions inside this domain's ownership boundary.
     *
     * @param link canonical x:Type and wire ID from objectIsLinked
     * @param rejected originally rejected step
     * @return safe matching rows, or a locked reference for an inaccessible/foreign object
     */
    List<Step> links(DirectoryReference link, Step rejected) {
        var matches =
                steps.stream()
                        .filter(
                                s ->
                                        s.writable()
                                                && s.kind().wire().equals(link.type())
                                                && s.id().equals(link.id())
                                                && !s.equals(rejected))
                        .filter(
                                s ->
                                        rejected.domain()
                                                || (s.effect() == Effect.MEMBERSHIP
                                                        && s.key().equals(rejected.id())))
                        .toList();
        return matches.isEmpty() ? List.of(blocker(link.type(), link.id())) : matches;
    }

    /**
     * Preserves a server link whose effect cannot be safely derived.
     *
     * @param type wire type
     * @param id reported ID
     * @return locked dependency
     */
    private Step blocker(String type, String id) {
        return new Step(Effect.BLOCKER, null, id, type, domain, "", type + " [" + id + "]");
    }

    /**
     * Recognizes account variants with qualified ownership semantics.
     *
     * @param variant registry discriminator
     * @return whether the account's ownership contract is known
     */
    private static boolean known(String variant) {
        return Set.of("User", "Group", "Resource").contains(Objects.toString(variant, ""));
    }

    /**
     * Describes the deletion of an identified, domain-owned object.
     *
     * @param kind target kind
     * @param id wire ID
     * @param variant account discriminator
     * @param row visible target
     * @return one owned destruction
     */
    private Step destroy(Kind kind, String id, String variant, DirectoryIndex.Row row) {
        return new Step(
                Effect.DESTROY, kind, id, "", domain, variant, row.label() + " [" + id + "]");
    }
}
