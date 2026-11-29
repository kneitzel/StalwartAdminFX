package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.*;
import java.util.*;

class ServerProfilesTest {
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
