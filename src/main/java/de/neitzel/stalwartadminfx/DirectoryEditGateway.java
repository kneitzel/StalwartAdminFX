package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.core.*;
import de.neitzel.net.jmap.stalwart.management.*;
import de.neitzel.net.jmap.stalwart.management.RegistryWriter.Kind;
import de.neitzel.net.stalwart.http.StalwartAccessDecision;
import de.neitzel.stalwartadminfx.DirectoryPlan.*;

import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Worker-side directory reads and qualified Stalwart 1.2.1 RegistryWriter dispatch for one editor.
 */
final class DirectoryEditGateway implements DirectoryPlan.Gateway {
    /** Owns the authenticated transports used to apply directory patches. */
    private final ProfileSessions sessions;
    /** Session that must still match the reviewed draft. */
    private final ProfileSessions.Context owner;
    /** Tests whether the originating editor is still valid. */
    private final BooleanSupplier open;
    /** Sends the qualified registry mutations. */
    private final RegistryWriter writer;

    /**
     * Binds the writer to one verified identity and an open editor.
     *
     * @param sessions authenticated session service
     * @param owner immutable profile/identity generation
     * @param open editor lifetime guard
     */
    DirectoryEditGateway(
            ProfileSessions sessions, ProfileSessions.Context owner, BooleanSupplier open) {
        this.sessions = sessions;
        this.owner = owner;
        this.open = open;
        writer =
                new RegistryWriter(
                        owner.client(),
                        owner.session(),
                        owner.accountId(),
                        owner.scopes(),
                        owner.info(),
                        owner.schema());
    }

    /**
     * Checks the qualified schema, scope, account writability and required permissions.
     *
     * @param owner authenticated session
     * @param kind directory registry type
     * @param create true for create, false for update
     * @return whether preflight, mutation and readback are available
     */
    static boolean allowed(ProfileSessions.Context owner, Kind kind, boolean create) {
        if (owner == null) return false;
        String prefix = "sys" + kind.wire().substring(2);
        return owner.allows(prefix + "Get")
                && (!create || owner.allows(prefix + "Query"))
                && StalwartAccessDecision.forWrite(
                                owner.session().accounts().get(owner.accountId()),
                                owner.scopes(),
                                owner.info(),
                                prefix + (create ? "Create" : "Update"),
                                owner.schema())
                        == StalwartAccessDecision.AVAILABLE;
    }

    /** Prevents off-thread work from using a closed or superseded editor. */
    private void check() {
        if (!open.getAsBoolean() || owner != sessions.current())
            throw new java.util.concurrent.CancellationException();
    }

    /** {@inheritDoc} */
    @Override
    public Object read(Change change, String id) {
        check();
        var t = change.target();
        var reader =
                new JmapReader(
                        owner.client(),
                        owner.session(),
                        owner.accountId(),
                        StalwartAccessDecision.CAPABILITY,
                        t.kind().wire());
        List<String> fields =
                switch (change.field()) {
                    case NAME -> List.of("name");
                    case DESCRIPTION -> List.of("description");
                    case ENABLE -> List.of("enable");
                    case MEMBERSHIP -> List.of("memberGroupIds");
                    case RECIPIENT -> List.of("recipients");
                    case ALIAS -> List.of("aliases");
                    case CREATE ->
                            t.kind() == Kind.DOMAIN ? List.of("name") : List.of("name", "domainId");
                    case READ_ONLY -> List.of("id");
                };
        var properties = new ArrayList<>(fields);
        if (t.kind() == Kind.ACCOUNT) properties.add("@type");
        List<String> ids;
        if (id == null) {
            if (change.field() != Field.CREATE) throw new IllegalStateException();
            var query =
                    t.kind() == Kind.MAILING_LIST
                            ? new JmapQuery(128)
                            : new JmapQuery(128).filter(Map.of("name", change.key()));
            var result =
                    completed(
                            sessions.read(
                                            owner,
                                            c -> reader.query(query).result().toCompletableFuture())
                                    .join());
            ids = result.ids();
        } else ids = List.of(id);
        var fetched =
                completed(
                        sessions.read(
                                        owner,
                                        c ->
                                                reader.get(ids, properties)
                                                        .result()
                                                        .toCompletableFuture())
                                .join());
        if (!fetched.notFound().isEmpty()) throw new IllegalStateException("Object unavailable");
        if (change.field() == Field.CREATE) {
            var proposed = (Map<?, ?>) change.after();
            for (var row : fetched.objects().values()) {
                if (id == null
                        && !(change.key().equalsIgnoreCase(Objects.toString(row.get("name"), ""))
                                && Objects.equals(proposed.get("domainId"), row.get("domainId"))))
                    continue;
                var value = new LinkedHashMap<String, Object>();
                for (Object field : proposed.keySet()) value.put((String) field, row.get(field));
                return value;
            }
            return null;
        }
        var row = fetched.objects().get(id);
        if (row == null
                || t.kind() == Kind.ACCOUNT && !Objects.equals(t.variant(), row.get("@type")))
            throw new IllegalStateException("Different owner variant");
        var field = fields.getFirst();
        if (!row.containsKey(field)) throw new IllegalStateException("Missing field");
        return switch (change.field()) {
            case MEMBERSHIP, RECIPIENT -> collection(row, field).containsKey(change.key());
            case ALIAS -> aliasValue(collection(row, field).get(change.key()));
            default -> row.get(field);
        };
    }

    /**
     * Keeps the qualified alias fields for comparison. No complete aliases collection is sent.
     *
     * @param raw selected alias entry, or null for a vacant key
     * @return value including name, domain, activation and optional description
     */
    static Map<String, Object> aliasValue(Object raw) {
        if (raw == null) return null;
        if (!(raw instanceof Map<?, ?> map)
                || !(map.get("name") instanceof String)
                || !(map.get("domainId") instanceof String)
                || !(map.get("enable") instanceof Boolean))
            throw new IllegalStateException("Missing alias fields");
        var copy = new LinkedHashMap<String, Object>();
        for (String key : List.of("name", "domainId", "enable", "description"))
            if (map.get(key) != null) copy.put(key, map.get(key));
        return Map.copyOf(copy);
    }

    /**
     * Requires an actual collection rather than interpreting a sparse response as empty.
     *
     * @param row projected registry object
     * @param field collection name
     * @return the wire collection including its original keys
     * @throws IllegalStateException if the collection is missing or has an unknown shape
     */
    private static Map<?, ?> collection(Map<String, Object> row, String field) {
        if (row.get(field) instanceof Map<?, ?> map) return map;
        throw new IllegalStateException("Incomplete collection");
    }

    /**
     * Rejects partial pages before deriving a comparison.
     *
     * @param result completed reader operation
     * @return the complete observation
     * @throws IllegalStateException if the query or retrieval was incomplete
     */
    private static JmapReadResult completed(JmapReadResult result) {
        if (result.status() != JmapReadResult.Status.COMPLETE)
            throw new IllegalStateException("Incomplete read");
        return result;
    }

    /** {@inheritDoc} */
    @Override
    public RegistryWriteResult write(Change change) {
        check();
        var t = change.target();
        var kind = t.kind();
        var value = change.after();
        if (!allowed(owner, kind, change.field() == Field.CREATE))
            return new RegistryWriteResult(
                    RegistryWriteResult.Status.REFUSED, t.id(), "permissionOrSchema", List.of());
        return sessions.read(
                        owner,
                        c -> {
                            check();
                            return switch (change.field()) {
                                case NAME, DESCRIPTION, ENABLE ->
                                        writer.updateScalar(
                                                kind,
                                                t.id(),
                                                t.variant(),
                                                change.field().name().toLowerCase(Locale.ROOT),
                                                value);
                                case MEMBERSHIP ->
                                        writer.membership(t.id(), change.key(), (Boolean) value);
                                case RECIPIENT ->
                                        writer.recipient(t.id(), change.key(), (Boolean) value);
                                case ALIAS -> {
                                    if (value == null)
                                        yield writer.removeAlias(
                                                kind, t.id(), t.variant(), change.key());
                                    var a = (Map<?, ?>) value;
                                    var name = (String) a.get("name");
                                    var domain = (String) a.get("domainId");
                                    boolean enabled = (Boolean) a.get("enable");
                                    yield change.before() == null
                                            ? writer.addAlias(
                                                    kind,
                                                    t.id(),
                                                    t.variant(),
                                                    change.key(),
                                                    name,
                                                    domain,
                                                    enabled)
                                            : writer.editAlias(
                                                    kind,
                                                    t.id(),
                                                    t.variant(),
                                                    change.key(),
                                                    name,
                                                    domain,
                                                    enabled);
                                }
                                case CREATE -> {
                                    var entry = (Map<?, ?>) value;
                                    var name = (String) entry.get("name");
                                    var domain = (String) entry.get("domainId");
                                    yield switch (kind) {
                                        case DOMAIN -> writer.createDomain(name);
                                        case ACCOUNT ->
                                                writer.createAccount(t.variant(), name, domain);
                                        case MAILING_LIST -> writer.createMailingList(name, domain);
                                        default -> throw new IllegalArgumentException();
                                    };
                                }
                                case READ_ONLY -> throw new IllegalArgumentException();
                            };
                        })
                .join();
    }
}
