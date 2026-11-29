package de.neitzel.stalwartadminfx;

import java.net.IDN;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A queue docking address scoped to an authenticated server, identity and account.
 *
 * @param namespace owning session namespace
 * @param kind queue overview, domain view or single message
 * @param value canonical domain or original queue ID; empty for the overview
 */
record QueueLocation(String namespace, Kind kind, String value) {
    /** Kinds of read-only queue views. */
    enum Kind {
        /** Unfiltered or interactively searched queue. */
        LIST,
        /** Queue restricted to one recipient domain. */
        DOMAIN,
        /** A single message and its recipient delivery evidence. */
        MESSAGE
    }

    /**
     * Identifies the profile, identity and account which owns this view.
     *
     * @return authenticated namespace owning this view
     */
    @Override
    public String namespace() {
        return namespace;
    }

    /**
     * Identifies the view represented by this address.
     *
     * @return overview, domain or individual message view
     */
    @Override
    public Kind kind() {
        return kind;
    }

    /**
     * Returns the stable value associated with this queue address.
     *
     * @return domain, original message ID, or an empty string for the ordinary list
     */
    @Override
    public String value() {
        return value;
    }

    private static final String UUID = "[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}";
    private static final Pattern ADDRESS =
            Pattern.compile(
                    "server-("
                            + UUID
                            + "-"
                            + UUID
                            + "-"
                            + UUID
                            + ")-QUEUE(?:-(DOMAIN|MESSAGE)-([A-Za-z0-9_-]{1,1360}))?");

    /**
     * Constructs the docking key used by domain navigation.
     *
     * @param owner authenticated profile and identity
     * @param domainName primary or alternate DNS name associated with a recipient
     * @throws IllegalArgumentException for an empty or invalid DNS name
     * @return stable ID for this domain-scoped queue
     */
    static String domain(ProfileSessions.Context owner, String domainName) {
        String name =
                domainName.endsWith(".")
                        ? domainName.substring(0, domainName.length() - 1)
                        : domainName;
        return key(
                owner,
                Kind.DOMAIN,
                IDN.toASCII(name, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT));
    }

    /**
     * Builds the canonical message-editor key, independent of its current page or filters.
     *
     * @param owner authenticated profile and identity
     * @param queueId opaque ID obtained from this account's queue
     * @throws IllegalArgumentException for an empty, overlong or control-bearing ID
     * @return stable message-editor ID
     */
    static String message(ProfileSessions.Context owner, String queueId) {
        return key(owner, Kind.MESSAGE, queueId);
    }

    /**
     * Encodes a queue ID or normalized domain as one path-safe docking component.
     *
     * @param owner authenticated session
     * @param kind message or domain view
     * @param value exact ID or canonical DNS name
     * @return persistable dockable ID
     * @throws IllegalArgumentException for an empty, overlong or control-bearing identifier
     */
    private static String key(ProfileSessions.Context owner, Kind kind, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0
                || bytes.length > 1020
                || value.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid queue location");
        return "server-"
                + owner.namespace()
                + "-QUEUE-"
                + kind
                + "-"
                + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Decodes a saved queue address and rejects malformed or noncanonical keys.
     *
     * @param id persisted dockable ID
     * @return parsed address, or null when the key is invalid or belongs to another view
     */
    static QueueLocation parse(String id) {
        var match = ADDRESS.matcher(id);
        if (!match.matches()) return null;
        if (match.group(2) == null) return new QueueLocation(match.group(1), Kind.LIST, "");
        try {
            var decoder = Base64.getUrlDecoder();
            var encoded = match.group(3);
            var decoded = new String(decoder.decode(encoded), StandardCharsets.UTF_8);
            if (!Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(decoded.getBytes(StandardCharsets.UTF_8))
                            .equals(encoded)
                    || decoded.codePoints().anyMatch(Character::isISOControl)) return null;
            var kind = Kind.valueOf(match.group(2));
            if (kind == Kind.DOMAIN
                    && (!IDN.toASCII(decoded, IDN.USE_STD3_ASCII_RULES)
                                    .toLowerCase(Locale.ROOT)
                                    .equals(decoded)
                            || decoded.endsWith("."))) return null;
            return new QueueLocation(match.group(1), kind, decoded);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
