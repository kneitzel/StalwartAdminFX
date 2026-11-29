package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;

import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Explicit integration test against a private, loopback-only Stalwart acceptance fixture. */
@org.junit.jupiter.api.extension.ExtendWith(FixtureTrust.class)
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
@FxTest
class ControlledProfileIT {
    /** Creates the fixture for one profile sign-in test. */
    ControlledProfileIT() {}

    /**
     * Signs in through the desktop with each restricted credential and checks the resulting permissions.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param directory isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void directoryAndQueueCredentialsCanSignInThroughTheDesktop(
            FxFixture fx, @TempDir Path directory) throws Exception {
        Path fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var keys =
                JsonParser.parseString(Files.readString(fixture.resolve("desktop-keys.json")))
                        .getAsJsonObject();
        URI origin = URI.create(config.get("base_url").getAsString());
        assertEquals("127.0.0.1", origin.getHost());
        assertEquals("https", origin.getScheme());
        var catalog = new ServerProfiles(directory);
        for (var role : new String[] {"directory", "queue"}) {
            catalog.save(
                    new ServerProfile(
                            UUID.randomUUID(),
                            role,
                            "integration",
                            origin,
                            ServerProfile.Method.API_KEY,
                            ""));
        }
        var files = new WorkspaceFiles(directory);
        var stage =
                fx.call(
                        () -> {
                            var main = new Stage();
                            new Workspace(main, files, Locale.ENGLISH);
                            main.show();
                            return main;
                        });
        try {
            for (int i = 0; i < 2; i++) {
                int index = i;
                var role = i == 0 ? "directory" : "queue";
                fx.run(
                        () -> {
                            var scene = stage.getScene();
                            ((ComboBox<?>) scene.lookup("#serverProfiles"))
                                    .getSelectionModel()
                                    .select(index);
                            ((PasswordField) scene.lookup("#profileKey"))
                                    .setText(keys.getAsJsonObject(role).get("token").getAsString());
                            ((Button) scene.lookup("#profileConnect")).fire();
                        });
                long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                while (System.nanoTime() < end
                        && fx.call(() -> stage.getScene().lookup("#openQueue").isDisabled()))
                    Thread.sleep(30);
                assertFalse(fx.call(() -> stage.getScene().lookup("#openQueue").isDisabled()));
                assertEquals(
                        i == 1,
                        fx.call(() -> stage.getScene().lookup("#openDirectory").isDisabled()));
                fx.run(() -> ((Button) stage.getScene().lookup("#openQueue")).fire());
            }
        } finally {
            fx.run(stage::hide);
        }
    }
}
