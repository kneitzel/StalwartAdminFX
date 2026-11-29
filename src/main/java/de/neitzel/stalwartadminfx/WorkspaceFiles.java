package de.neitzel.stalwartadminfx;

import com.google.gson.Gson;
import de.neitzel.fx.docking.LayoutSnapshot;
import javafx.geometry.Rectangle2D;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;

/** Reads local workspace data at startup and atomically replaces files on save. */
final class WorkspaceFiles {
    /**
     * Application preferences alongside the versioned docking layout.
     * @param layout arrangement and stable dockable identifiers
     * @param frame optional bounds of the main window
     * @param language BCP 47 language tag
     * @param theme bundled theme identifier
     */
    record Saved(LayoutSnapshot layout, Rectangle2D frame, String language, String theme) { }

    /** Gives the workspace its validated profile catalog.
     * @return catalog, or null if its metadata is unreadable
     */
    ServerProfiles profiles() { return profiles; }

    /** Stable dockable IDs for the two locally persisted note editors. */
    static final List<String> NOTES = List.of("domain-note", "queue-note");
    /** Absolute application configuration directory. */
    private final Path directory;
    /** Codec supporting the versioned layout and typed docking identifiers. */
    private final Gson json = WorkspaceJson.create();
    /** In-memory note text indexed by stable dockable ID. */
    private final Map<String, String> notes = new ConcurrentHashMap<>();
    /** Validated profile catalog, or null when its file could not be loaded. */
    private ServerProfiles profiles;
    /** Last loaded layout and preferences, or null for a fresh workspace. */
    private Saved saved;
    /** Diagnostic from loading workspace state, or null on success. */
    private String loadError;

    /**
     * Loads the initial layout and local notes.
     * @param directory application-owned configuration directory
     */
    WorkspaceFiles(Path directory) {
        this.directory = directory.toAbsolutePath();
        try { profiles = new ServerProfiles(this.directory); }
        catch (IOException unavailable) { /* The profile toolbar reports an unreadable catalog. */ }
        try {
            String content = read("layout.json");
            if (content != null) {
                saved = json.fromJson(content, Saved.class);
                if (saved == null || saved.layout() == null) throw new IOException("Invalid layout.json");
            }
        } catch (IOException | RuntimeException error) {
            loadError = error.getMessage();
            saved = null;
        }
        for (String note : NOTES) {
            try {
                String text = read(note + ".txt");
                notes.put(note, text == null ? "" : text);
            } catch (IOException error) {
                loadError = error.getMessage();
            }
        }
    }

    /**
     * Reads a workspace file as UTF-8.
     * @param name local file name
     * @return contents, or null for a missing file
     * @throws IOException on any other read failure
     */
    private String read(String name) throws IOException {
        try { return Files.readString(directory.resolve(name)); }
        catch (NoSuchFileException absent) { return null; }
    }

    /**
     * Returns the base directory for local workspace files and diagnostic history.
     * @return absolute directory chosen at launch
     */
    Path directory() { return directory; }

    /**
     * Exposes the layout loaded during startup.
     * @return previous preferences or null for a fresh workspace
     */
    Saved saved() { return saved; }

    /**
     * Reports a failure to read saved data.
     * @return failure detail or null after successful startup
     */
    String loadError() { return loadError; }

    /**
     * Looks up the most recently saved value without waiting for an in-flight disk write.
     * @param id configured note ID
     * @return saved text, or null if unreadable
     */
    String note(String id) { return notes.get(id); }

    /**
     * Replaces a local document on the workspace writer and publishes its baseline after the disk write succeeds.
     * @param id configured local note ID
     * @param text UTF-8 text to store
     * @throws IOException if saving fails
     */
    void saveNote(String id, String text) throws IOException {
        if (!NOTES.contains(id)) throw new IllegalArgumentException("Unknown note");
        write(id + ".txt", text);
        notes.put(id, text);
    }

    /**
     * Stores a detached snapshot and its preferences.
     * @param value layout without editor contents
     * @throws IOException if persistence fails
     */
    void saveLayout(Saved value) throws IOException { write("layout.json", json.toJson(value)); }

    /**
     * Replaces the target with a completed temporary file in its own directory.
     * @param name local file name
     * @param text UTF-8 content
     * @throws IOException if creating, replacing or cleaning up the temporary file fails
     */
    private void write(String name, String text) throws IOException {
        Files.createDirectories(directory);
        Path tmp = Files.createTempFile(directory, name, ".tmp");
        try {
            Files.writeString(tmp, text);
            try { Files.move(tmp, directory.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(tmp, directory.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(tmp); }
    }
}
