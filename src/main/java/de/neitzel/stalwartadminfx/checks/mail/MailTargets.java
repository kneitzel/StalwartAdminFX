package de.neitzel.stalwartadminfx.checks.mail;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Loads the non-secret mail path catalog for either the workbench or a headless runner. */
public final class MailTargets {
    /** Codec for the workspace's mail-target definitions. */
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    /** Provides file-based loading and saving of mail targets. */
    private MailTargets() {}

    /**
     * Reads explicit delivery targets in operator order.
     *
     * @param workspace directory containing mail-targets.json
     * @return validated immutable targets; empty if no catalog has been created
     * @throws IOException for unreadable or malformed configuration or duplicate UUIDs
     */
    public static List<MailTarget> load(Path workspace) throws IOException {
        String text;
        try {
            text = Files.readString(workspace.resolve("mail-targets.json"));
        } catch (NoSuchFileException absent) {
            return List.of();
        }
        try {
            var items = List.of(JSON.fromJson(text, MailTarget[].class));
            if (items.stream().map(MailTarget::id).distinct().count() != items.size())
                throw new IllegalArgumentException("Duplicate target");
            return items;
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid mail-targets.json", invalid);
        }
    }

    /**
     * Replaces the catalog from the desktop's serial configuration writer.
     *
     * @param workspace directory containing mail-targets.json
     * @param targets complete validated endpoint list
     * @throws IOException when the replacement file cannot be written
     * @throws IllegalArgumentException for duplicate target UUIDs
     */
    public static void save(Path workspace, List<MailTarget> targets) throws IOException {
        if (targets.stream().map(MailTarget::id).distinct().count() != targets.size())
            throw new IllegalArgumentException("Duplicate target");
        Files.createDirectories(workspace);
        var file = workspace.resolve("mail-targets.json");
        var tmp = Files.createTempFile(workspace, "mail-targets-", ".tmp");
        try {
            Files.writeString(tmp, JSON.toJson(targets));
            try {
                Files.move(
                        tmp,
                        file,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unavailable) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
