package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.Task;

import java.util.*;

/** Immutable, session-local directory index and typed relationship resolution. */
final class DirectoryIndex {
    /** Category shown in the directory grid. */
    enum Kind {
        /** A domain, including its distinct DNS-name aliases as fields. */
        DOMAIN,
        /** An account with the User discriminator. */
        USER,
        /** An account with the Group discriminator. */
        GROUP,
        /** A resource account, such as a room. */
        RESOURCE,
        /** An account with another or unavailable registry discriminator. */
        ACCOUNT,
        /** A mailing list with stored recipient addresses. */
        LIST,
        /** An email alias embedded in its account or mailing list. */
        ALIAS,
        /** A domain signing key and its public selector metadata. */
        DKIM,
        /** A management task related to a domain. */
        TASK,
        /** A workbench command available to the current identity. */
        ACTION
    }

    /**
     * A searchable directory object or command. Keys and relationships are scoped by the current
     * identity.
     *
     * @param key type-qualified record identity
     * @param kind display category
     * @param label user-visible object name
     * @param address primary or alias address
     * @param domain primary or alias domain ID
     * @param owner alias owner key
     * @param active nullable activation flag
     * @param record typed allowlisted registry projection
     */
    record Row(
            String key,
            Kind kind,
            String label,
            String address,
            String domain,
            String owner,
            Boolean active,
            Object record) {}

    /**
     * Inspector field or navigable relationship. Stored recipient spelling is retained in value.
     *
     * @param label localized field key
     * @param value field value or link caption
     * @param target related object key, or null for a scalar or unresolved relationship
     * @param localized whether value is a localized status key
     */
    record Detail(String label, String value, String target, boolean localized) {
        /**
         * Creates a detail whose text preserves the stored value.
         *
         * @param label localized field name
         * @param value literal display value
         * @param target related record key or null
         */
        Detail(String label, String value, String target) {
            this(label, value, target, false);
        }
    }

    /** Typed records collected from confirmed pages on the loader thread. */
    static final class Data {
        /** Starts an empty collection for one directory scan. */
        Data() {}

        /** Domain records keyed by their original registry IDs. */
        final Map<String, DirectoryDomain> domains = new LinkedHashMap<>();
        /** Account variants keyed by their original registry IDs. */
        final Map<String, DirectoryAccount> accounts = new LinkedHashMap<>();
        /** Mailing lists with their stored recipients, keyed by registry ID. */
        final Map<String, MailingList> lists = new LinkedHashMap<>();
        /** Visible signing-key metadata keyed by registry ID. */
        final Map<String, DkimSignature> signatures = new LinkedHashMap<>();
        /** Optional management tasks observed in the current scan. */
        final Map<String, Task> tasks = new LinkedHashMap<>();
        /** Default domain ID from the system settings, or null when unavailable. */
        String defaultDomain;
        /** Whether the server supplied a default domain reference. */
        boolean settingsKnown;
        /** Whether the active identity may query and read queue messages. */
        boolean queueAllowed;
    }

    /** Rows keyed by their type-qualified in-memory identities in insertion order. */
    private final Map<String, Row> rows = new LinkedHashMap<>();
    /** Maps opaque editor identifiers back to accessible directory objects. */
    private final Map<String, Row> editors = new HashMap<>();
    /** Maps folded primary and alias domain names to their registry IDs. */
    private final Map<String, String> domainNames = new HashMap<>();
    /** Maps normalized addresses to candidate identities for relationship resolution. */
    private final Map<String, Set<String>> addresses = new HashMap<>();
    /** Indexes directory objects by the domain to which they belong. */
    private final Map<String, List<Row>> domainRows = new HashMap<>();
    /** Indexes aliases and other owned rows by owner identity. */
    private final Map<String, List<Row>> owned = new HashMap<>();
    /** Indexes visible member accounts by their group identity. */
    private final Map<String, List<Row>> members = new HashMap<>();
    /** Current default-domain registry identifier, when known. */
    private final String defaultDomain;
    /** Whether the server settings were available in this snapshot. */
    private final boolean settingsKnown;
    /** Stable iteration order for search and paged display. */
    private final List<Row> snapshot;

    /**
     * Indexes confirmed records, aliases, actions and resolvable relationships.
     *
     * @param data fully or partly loaded collections from one identity
     */
    DirectoryIndex(Data data) {
        defaultDomain = data.defaultDomain;
        settingsKnown = data.settingsKnown;
        for (var domain : data.domains.values()) {
            add(
                    new Row(
                            "d:" + domain.id(),
                            Kind.DOMAIN,
                            display(domain.name(), domain.id()),
                            null,
                            null,
                            null,
                            domain.enabled(),
                            domain));
            if (domain.name() != null) domainNames.put(fold(domain.name()), domain.id());
            if (domain.aliases() != null)
                for (String alias : domain.aliases()) domainNames.put(fold(alias), domain.id());
        }
        for (var account : data.accounts.values()) {
            Kind kind =
                    switch (Objects.toString(account.variant(), "")) {
                        case "User" -> Kind.USER;
                        case "Group" -> Kind.GROUP;
                        case "Resource" -> Kind.RESOURCE;
                        default -> Kind.ACCOUNT;
                    };
            var row =
                    new Row(
                            "a:" + account.id(),
                            kind,
                            display(account.name(), account.id()),
                            primary(account.emailAddress(), account.name(), account.domain(), data),
                            id(account.domain()),
                            null,
                            null,
                            account);
            add(row);
            if (account.groups() != null)
                for (var group : account.groups())
                    members.computeIfAbsent("a:" + group.id(), k -> new ArrayList<>()).add(row);
            aliases(row, account.aliases(), data);
        }
        for (var list : data.lists.values()) {
            var row =
                    new Row(
                            "l:" + list.id(),
                            Kind.LIST,
                            display(list.name(), list.id()),
                            primary(list.emailAddress(), list.name(), list.domain(), data),
                            id(list.domain()),
                            null,
                            null,
                            list);
            add(row);
            aliases(row, list.aliases(), data);
        }
        for (var key : data.signatures.values())
            add(
                    new Row(
                            "k:" + key.id(),
                            Kind.DKIM,
                            display(key.selector(), key.id()),
                            null,
                            id(key.domain()),
                            null,
                            null,
                            key));
        for (var task : data.tasks.values())
            add(
                    new Row(
                            "t:" + task.id(),
                            Kind.TASK,
                            display(task.type(), task.id()),
                            null,
                            task.domainId(),
                            null,
                            null,
                            task));
        add(new Row("action:refresh", Kind.ACTION, "dir.refresh", null, null, null, null, null));
        if (data.queueAllowed)
            add(new Row("action:queue", Kind.ACTION, "openQueue", null, null, null, null, null));
        snapshot = List.copyOf(rows.values());
    }

    /**
     * Resolves the primary address when the registry only supplies its name and domain reference.
     *
     * @param reported server-computed address, if available
     * @param name stored local part
     * @param domain primary domain reference
     * @param data confirmed domain records
     * @return original server address or a fully resolved address, null when unavailable
     */
    private static String primary(
            String reported, String name, DirectoryReference domain, Data data) {
        if (reported != null) return reported;
        var target = data.domains.get(id(domain));
        return name != null && target != null && target.name() != null
                ? name + "@" + target.name()
                : null;
    }

    /**
     * Indexes embedded aliases with the original storage key, remote domain and owner.
     *
     * @param owner enclosing account or list
     * @param aliases projected keyed alias list, null when unavailable
     * @param data confirmed domain metadata
     */
    private void aliases(Row owner, Map<String, EmailAlias> aliases, Data data) {
        if (aliases == null) return;
        for (var alias : aliases.values()) {
            String domain = id(alias.domain());
            var target = data.domains.get(domain);
            String address =
                    alias.name() != null && target != null && target.name() != null
                            ? alias.name() + "@" + target.name()
                            : null;
            var row =
                    new Row(
                            "alias:" + owner.key() + "\u0000" + alias.key(),
                            Kind.ALIAS,
                            display(address, display(alias.name(), alias.key())),
                            address,
                            domain,
                            owner.key(),
                            alias.enabled(),
                            alias);
            owned.computeIfAbsent(owner.key(), k -> new ArrayList<>()).add(row);
            add(row);
        }
    }

    /**
     * Registers an object and its searchable relations.
     *
     * @param row projected record
     */
    private void add(Row row) {
        rows.put(row.key(), row);
        editors.put(DirectoryLocation.digest(row.key()).toString(), row);
        if (row.domain() != null)
            domainRows.computeIfAbsent(row.domain(), k -> new ArrayList<>()).add(row);
        if (row.address() != null)
            addresses
                    .computeIfAbsent(addressKey(row.address()), k -> new HashSet<>())
                    .add(row.owner() == null ? row.key() : row.owner());
    }

    /**
     * Finds a domain by its verified primary DNS name or a registry alias.
     *
     * @param name recipient domain from a queue envelope
     * @return indexed domain row or null when the visible records contain no match
     */
    Row domain(String name) {
        String id = domainNames.get(fold(name));
        return id == null ? null : rows.get("d:" + id);
    }

    /**
     * Normalizes case and maps a domain alias to the canonical domain ID.
     *
     * @param address address used for lookup
     * @return internal correlation key preserving the original value for display
     */
    private String addressKey(String address) {
        int at = address.lastIndexOf('@');
        if (at < 0) return fold(address);
        String host = fold(address.substring(at + 1));
        return fold(address.substring(0, at)) + "@" + domainNames.getOrDefault(host, "dns:" + host);
    }

    /**
     * Checks the default-domain relationship read for this authenticated snapshot.
     *
     * @param id domain selected for deletion
     * @return whether the loaded settings identify a different default domain
     */
    boolean permitsDomainDeletion(String id) {
        return settingsKnown && defaultDomain != null && !id.equals(defaultDomain);
    }

    /**
     * Resolves a persisted object editor against the current index.
     *
     * @param editor opaque layout ID
     * @return matching object in this index or null
     */
    Row editor(String editor) {
        return editors.get(editor.substring(editor.length() - 36));
    }

    /**
     * Resolves a relationship target by its scoped index key.
     *
     * @param key typed object key
     * @return matching object or null
     */
    Row row(String key) {
        return rows.get(key);
    }

    /**
     * Returns the stable row snapshot for background filtering and sorting.
     *
     * @return all indexed records and commands from the confirmed pages
     */
    List<Row> rows() {
        return snapshot;
    }

    /**
     * Resolves the visible name of an embedded alias owner.
     *
     * @param row search result
     * @return owner name, or empty for an unowned row
     */
    String ownerName(Row row) {
        var owner = rows.get(row.owner());
        return owner == null ? "" : owner.label();
    }

    /**
     * Builds the scalar and navigable fields for an indexed record.
     *
     * @param row directory selection
     * @return scalar fields and resolved object relationships
     */
    List<Detail> details(Row row) {
        var values = new ArrayList<Detail>();
        field(values, row.kind() == Kind.ALIAS ? "dir.aliasAddress" : "dir.primary", row.address());
        ref(values, "dir.domain", row.domain() == null ? null : "d:" + row.domain());
        ref(values, "dir.owner", row.owner());
        switch (row.record()) {
            case DirectoryDomain d -> {
                if (settingsKnown)
                    symbol(
                            values,
                            "dir.default",
                            d.id().equals(defaultDomain) ? "dir.yes" : "dir.no");
                else symbol(values, "dir.default", "dir.unknown");
                if (d.aliases() != null)
                    for (String alias : d.aliases()) field(values, "dir.domainAlias", alias);
                else symbol(values, "dir.domainAlias", "dir.unknown");
                for (var related : domainRows.getOrDefault(d.id(), List.of()))
                    ref(values, "dir." + related.kind().name(), related.key());
                field(values, "dir.description", d.description());
            }
            case DirectoryAccount a -> {
                field(values, "dir.variant", a.variant());
                field(values, "dir.kind", a.kind());
                if (a.groups() != null)
                    for (var group : a.groups()) ref(values, "dir.GROUP", "a:" + group.id());
                if (a.delegates() != null)
                    for (var delegate : a.delegates())
                        ref(values, "dir.delegate", "a:" + delegate.id());
                for (var member : members.getOrDefault(row.key(), List.of()))
                    ref(values, "dir.member", member.key());
                field(values, "dir.description", a.description());
            }
            case MailingList l -> {
                if (l.recipients() == null) symbol(values, "dir.recipient", "dir.unknown");
                else
                    for (String raw : l.recipients()) {
                        var candidates = addresses.getOrDefault(addressKey(raw), Set.of());
                        values.add(
                                new Detail(
                                        "dir.recipient",
                                        raw,
                                        candidates.size() == 1
                                                ? candidates.iterator().next()
                                                : null));
                    }
                field(values, "dir.description", l.description());
            }
            case EmailAlias a -> {
                var owner = row(row.owner());
                field(values, "dir.ownerPrimary", owner == null ? null : owner.address());
                if (owner != null && owner.domain() != null && row.domain() != null)
                    symbol(
                            values,
                            "dir.foreign",
                            owner.domain().equals(row.domain()) ? "dir.no" : "dir.yes");
                field(values, "dir.storage", a.key());
                field(values, "dir.description", a.description());
            }
            case DkimSignature d -> {
                field(values, "dir.algorithm", d.algorithm());
                field(values, "dir.phase", d.stage());
                field(values, "dir.created", d.createdAt());
                field(values, "dir.next", d.nextTransitionAt());
            }
            case Task t -> {
                field(values, "dir.next", t.due());
                field(values, "dir.taskAccount", t.accountName());
                if (t.accountId() != null) ref(values, "dir.ACCOUNT", "a:" + t.accountId());
                var status = t.status();
                if (status != null) {
                    field(values, "dir.phase", status.type());
                    field(values, "dir.reason", status.failureReason());
                    field(values, "dir.attempt", status.attemptNumber());
                    field(values, "dir.attempt", status.failedAttemptNumber());
                    field(values, "dir.created", status.createdAt());
                    field(values, "dir.next", status.due());
                }
            }
            case null, default -> {}
        }
        if (row.kind() == Kind.DOMAIN || row.kind() == Kind.ALIAS)
            symbol(
                    values,
                    "dir.activation",
                    row.active() == null
                            ? "dir.unknown"
                            : row.active() ? "dir.enabled" : "dir.disabled");
        for (var alias : owned.getOrDefault(row.key(), List.of()))
            ref(values, "dir.ALIAS", alias.key());
        return values;
    }

    /**
     * Adds a navigable relationship if its target exists in the loaded index.
     *
     * @param details output fields
     * @param label relationship translation key
     * @param key typed target key
     */
    private void ref(List<Detail> details, String label, String key) {
        if (key == null) return;
        var target = rows.get(key);
        details.add(
                new Detail(
                        label,
                        target == null ? key.substring(key.indexOf(':') + 1) : target.label(),
                        target == null ? null : key));
    }

    /**
     * Reads the optional typed reference.
     *
     * @param ref registry link
     * @return target ID or null
     */
    private static String id(DirectoryReference ref) {
        return ref == null ? null : ref.id();
    }

    /**
     * Chooses a caption when a field is missing.
     *
     * @param value projected name
     * @param fallback fallback identifier
     * @return display caption
     */
    private static String display(String value, String fallback) {
        return value == null ? fallback : value;
    }

    /**
     * Normalizes directory lookup text independently of UI locale.
     *
     * @param value original text
     * @return lowercase lookup text
     */
    private static String fold(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    /**
     * Adds a localized state value to the inspector.
     *
     * @param details output items
     * @param label field key
     * @param value localized value key
     */
    private static void symbol(List<Detail> details, String label, String value) {
        details.add(new Detail(label, value, null, true));
    }

    /**
     * Adds an available literal registry field without interpreting its contents as UI syntax.
     *
     * @param details output items
     * @param label field key
     * @param value registry value or null
     */
    private static void field(List<Detail> details, String label, Object value) {
        if (value != null) details.add(new Detail(label, value.toString(), null));
    }
}
