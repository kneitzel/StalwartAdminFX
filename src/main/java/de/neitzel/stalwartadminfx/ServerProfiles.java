package de.neitzel.stalwartadminfx;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Persists profile metadata separately from editor layouts and credentials. */
final class ServerProfiles {
    /** Path of the persisted profile catalog. */
    private final Path file;
    /** Codec for public server profile metadata. */
    private final Gson json = new Gson();
    /** Configured profiles in display order, keyed by stable ID. */
    private final Map<UUID, ServerProfile> profiles = new LinkedHashMap<>();
    /** Immutable profile list published to readers. */
    private volatile List<ServerProfile> snapshot;

    /**
     * Reads and validates non-secret profile metadata before the workspace opens.
     *
     * @param directory workspace configuration directory
     * @throws IOException if an existing profile catalog cannot be read or validated
     */
    ServerProfiles(Path directory) throws IOException {
        file = directory.resolve("profiles.json");
        try {
            var values =
                    Objects.requireNonNull(
                            json.fromJson(Files.readString(file), ServerProfile[].class));
            for (var value : values) {
                if (profiles.putIfAbsent(value.id(), value) != null)
                    throw new IllegalArgumentException();
            }
        } catch (NoSuchFileException empty) {
            // A new workspace starts without profiles.
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid profile catalog");
        }
        snapshot = List.copyOf(profiles.values());
    }

    /**
     * Obtains the last committed catalog without waiting for disk I/O.
     *
     * @return immutable profiles in their display order
     */
    List<ServerProfile> all() {
        return snapshot;
    }

    /**
     * Replaces one profile only after its complete catalog has been written successfully.
     *
     * @param profile validated non-secret profile
     * @throws IOException if the replacement cannot be saved
     */
    synchronized void save(ServerProfile profile) throws IOException {
        var updated = new LinkedHashMap<>(profiles);
        updated.put(profile.id(), profile);
        Files.createDirectories(file.getParent());
        var tmp = Files.createTempFile(file.getParent(), "profiles", ".tmp");
        try {
            Files.writeString(tmp, json.toJson(updated.values()));
            try {
                Files.move(
                        tmp,
                        file,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unavailable) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            profiles.put(profile.id(), profile);
            snapshot = List.copyOf(profiles.values());
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
