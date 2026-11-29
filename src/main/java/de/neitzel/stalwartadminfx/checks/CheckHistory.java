package de.neitzel.stalwartadminfx.checks;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.NoSuchFileException;
import java.time.Duration;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Single-owner journal. The engine serializes edits; opening a second writer fails until close. */
final class CheckHistory implements AutoCloseable {
    /**
     * Versioned on-disk document.
     * @param version format version
     * @param runs latest durable checkpoint by run ID
     * @param retention explicitly configured days by profile
     */
    private record Data(int version, Map<UUID, CheckRun> runs, Map<UUID, Integer> retention) { }
    /** Codec for the versioned history document. */
    private final Gson gson = new Gson();
    /** Destination of atomically published history checkpoints. */
    private final Path file;
    /** Channel holding the exclusive journal lock until close. */
    private final FileChannel lock;
    /** Last accepted history document including retention settings. */
    private Data data;

    /**
     * Acquires the workspace history and validates the existing journal before accepting edits.
     * @param directory directory holding history.json and the exclusive lock
     * @throws IOException if locking, reading or validating the journal fails
     */
    CheckHistory(Path directory) throws IOException {
        Files.createDirectories(directory);
        file = directory.resolve("history.json");
        lock = FileChannel.open(directory.resolve("history.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (lock.tryLock() == null) throw new IOException("Check history is in use");
            data = read(file);
        } catch (OverlappingFileLockException inUse) {
            lock.close();
            throw new IOException("Check history is in use", inUse);
        } catch (RuntimeException invalid) {
            lock.close();
            throw new IOException("Invalid check history", invalid);
        } catch (IOException failure) {
            lock.close();
            throw failure;
        }
    }

    /** Reads one atomically published checkpoint without acquiring a writer lock.
     * @param file journal path
     * @return validated data or an empty journal when absent
     * @throws IOException if reading or decoding fails */
    private static Data read(Path file) throws IOException {
        try {
            var data=new Gson().fromJson(Files.readString(file),Data.class);
            if(data==null || data.version()!=1 || data.runs()==null || data.retention()==null)
                throw new IOException("Invalid check history");
            if(data.runs().entrySet().stream().anyMatch(entry->entry.getKey()==null || entry.getValue()==null
                    || !entry.getKey().equals(entry.getValue().id())))
                throw new IOException("Invalid run in check history");
            return data;
        } catch (NoSuchFileException missing) { return new Data(1,Map.of(),Map.of()); }
        catch (RuntimeException malformed) { throw new IOException("Invalid check history",malformed); }
    }

    /** Reads committed checkpoints while the runner keeps exclusive writer ownership.
     * @param directory journal directory
     * @return immutable newest-first checkpoints
     * @throws IOException when the on-disk snapshot is invalid */
    static List<CheckRun> snapshot(Path directory) throws IOException {
        return ordered(read(directory.resolve("history.json")));
    }

    /** Lists an immutable snapshot in history display order.
     * @param data validated journal state
     * @return newest runs first with stable ID ordering for ties */
    private static List<CheckRun> ordered(Data data) {
        return data.runs().values().stream().sorted(Comparator.comparingLong(CheckRun::started).reversed()
                .thenComparing(CheckRun::id)).toList();
    }

    /**
     * Returns an immutable, newest-first view of the committed history.
     * @return committed checkpoints sorted by start and ID
     */
    List<CheckRun> runs() {
        return ordered(data);
    }

    /**
     * Records a checkpoint, making it visible only after successful persistence.
     * @param run checkpoint to insert or replace
     * @throws IOException if the file cannot be replaced
     */
    void save(CheckRun run) throws IOException {
        var runs = new HashMap<>(data.runs());
        runs.put(run.id(), run);
        commit(new Data(1, runs, data.retention()));
    }

    /**
     * Returns the stored retention policy in days, defaulting to thirty days for a new profile.
     * @param profile policy owner
     * @return retained days
     */
    int retention(UUID profile) { return data.retention().getOrDefault(profile, 30); }

    /**
     * Applies updated profile settings and expires terminal runs in the same journal replacement.
     * @param now current UTC epoch milliseconds
     * @param profile owner of the new setting, or null to keep existing policies
     * @param days retention for the selected owner, ignored without an owner
     * @throws IOException if the change cannot be committed
     */
    void prune(long now, UUID profile, int days) throws IOException {
        var settings = new HashMap<>(data.retention());
        if (profile != null) settings.put(profile, days);
        var retained = new HashMap<>(data.runs());
        retained.values().removeIf(run -> run.ended() != null && run.ended() <= now
                - Duration.ofDays(settings.getOrDefault(run.profile(), 30)).toMillis());
        if (retained.size() != data.runs().size() || !settings.equals(data.retention())) {
            commit(new Data(1, retained, settings));
        }
    }

    /**
     * Marks unfinished runs at the last evidenced timestamp before applying expiration.
     * @param now recovery time in UTC epoch milliseconds
     * @throws IOException if recovery or expiry cannot be saved
     */
    void recover(long now) throws IOException {
        for (var run : runs()) {
            if (run.status() != CheckRun.Status.RUNNING) continue;
            long lastSeen = run.started();
            if (!run.steps().isEmpty()) {
                var phase = run.steps().getLast();
                lastSeen = phase.ended() == null ? phase.started() : phase.ended();
            }
            save(run.record(CheckRun.Status.INTERRUPTED, lastSeen, true));
        }
        prune(now, null, 0);
    }

    /**
     * Replaces the entire metadata-only journal with a completed UTF-8 file in the same directory.
     * @param updated replacement data
     * @throws IOException if creating, replacing or cleaning up the temporary file fails
     */
    private void commit(Data updated) throws IOException {
        Path temp = Files.createTempFile(file.getParent(), "history-", ".tmp");
        try {
            Files.writeString(temp, gson.toJson(updated));
            try { Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            data = updated;
        } finally { Files.deleteIfExists(temp); }
    }

    /**
     * Releases the operating system's journal lock.
     * @throws IOException if the lock channel cannot be closed
     */
    @Override public void close() throws IOException { lock.close(); }
}
