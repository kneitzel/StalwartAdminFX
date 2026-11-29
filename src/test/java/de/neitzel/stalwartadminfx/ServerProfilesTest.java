package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.*;
import java.util.*;

/** Exercises concurrent profile catalog reads and persistence of credential-free profile metadata. */
class ServerProfilesTest {
    /** Creates the fixture for one profile persistence test. */
    ServerProfilesTest() {}

    /**
     * Reads the catalog while another thread owns the save monitor.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if profile storage or thread coordination fails
     */
    @Test
    void catalogRemainsReadableWhileWriterOwnsTheSaveMonitor(@TempDir Path dir) throws Exception {
        var catalog = new ServerProfiles(dir);
        var profile =
                new ServerProfile(
                        UUID.randomUUID(),
                        "Mail",
                        "test",
                        URI.create("https://mail.test"),
                        ServerProfile.Method.API_KEY,
                        "");
        catalog.save(profile);
        try (var workers = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            synchronized (catalog) {
                var snapshot =
                        workers.submit(catalog::all).get(2, java.util.concurrent.TimeUnit.SECONDS);
                assertEquals(List.of(profile), snapshot);
                assertThrows(UnsupportedOperationException.class, snapshot::clear);
            }
        }
    }

    /**
     * Reloads saved connection settings and rejects attempts to embed credentials in the profile.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if profile storage or thread coordination fails
     */
    @Test
    void profileSurvivesRestartAndCannotEmbedCredentials(@TempDir Path dir) throws Exception {
        var identity = UUID.randomUUID();
        var profile =
                new ServerProfile(
                        identity,
                        "Staging",
                        "Test",
                        URI.create("https://mail.example"),
                        ServerProfile.Method.OAUTH,
                        "desktop");
        var store = new ServerProfiles(dir);
        store.save(profile);
        assertEquals(List.of(profile), new ServerProfiles(dir).all());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new ServerProfile(
                                identity,
                                "Unsafe",
                                "",
                                URI.create("https://name:password@mail.example"),
                                ServerProfile.Method.API_KEY,
                                ""));
        assertNotEquals(
                profile.secretId(),
                new ServerProfile(
                                identity,
                                "Staging",
                                "Test",
                                URI.create("https://new.example"),
                                ServerProfile.Method.OAUTH,
                                "desktop")
                        .secretId());
    }
}
