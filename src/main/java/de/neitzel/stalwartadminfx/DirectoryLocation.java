package de.neitzel.stalwartadminfx;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;

/** Persistent, identity-scoped directory location. Layout IDs contain opaque identifiers. */
final class DirectoryLocation {
    private static final String UUID_PATTERN = "[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}";
    private static final Pattern DETAIL =
            Pattern.compile("directory-(?:" + UUID_PATTERN + "-){3}" + UUID_PATTERN);

    private DirectoryLocation() {}

    /**
     * Recognizes saved directory object editors.
     *
     * @param id stored layout ID
     * @return whether it identifies a directory editor
     */
    static boolean matches(String id) {
        return DETAIL.matcher(id).matches();
    }

    /**
     * Derives a persistent editor ID scoped to the active profile and authenticated identity.
     *
     * @param owner authenticated session
     * @param key type-qualified in-memory key
     * @return opaque editor ID
     */
    static String object(ProfileSessions.Context owner, String key) {
        return "directory-" + owner.namespace() + "-" + digest(key);
    }

    /**
     * Maps an in-memory record key to its opaque editor component.
     *
     * @param key type-qualified directory identity
     * @return stable digest for editor lookup
     */
    static UUID digest(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }
}
