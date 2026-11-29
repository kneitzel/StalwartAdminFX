package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;
import de.neitzel.fx.view.DataGrid;

import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

/** Read-only qualification through the real desktop profile and directory controls. */
@org.junit.jupiter.api.extension.ExtendWith(FixtureTrust.class)
@FxTest
@EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
class ControlledDirectoryIT {
    /** Creates the fixture for one directory read test. */
    ControlledDirectoryIT() {}

    /**
     * Signs in to the controlled Stalwart instance and inspects its active directory through the desktop.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void readsActiveDirectoryOnControlledServer(FxFixture fx, @TempDir Path path) throws Exception {
        var fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var credentials =
                JsonParser.parseString(Files.readString(fixture.resolve("desktop-keys.json")))
                        .getAsJsonObject();
        var origin = URI.create(config.get("base_url").getAsString());
        assertEquals("127.0.0.1", origin.getHost());
        assertEquals("https", origin.getScheme());
        new ServerProfiles(path)
                .save(
                        new ServerProfile(
                                UUID.randomUUID(),
                                "Directory",
                                "fixture",
                                origin,
                                ServerProfile.Method.API_KEY,
                                ""));
        var stage =
                fx.call(
                        () -> {
                            Stage s = new Stage();
                            new Workspace(s, new WorkspaceFiles(path), Locale.ENGLISH);
                            s.show();
                            return s;
                        });
        try {
            fx.run(
                    () -> {
                        ((PasswordField) stage.getScene().lookup("#profileKey"))
                                .setText(
                                        credentials
                                                .getAsJsonObject("directory")
                                                .get("token")
                                                .getAsString());
                        ((Button) stage.getScene().lookup("#profileConnect")).fire();
                    });
            fx.await(
                    "profile sign-in",
                    () -> !((Button) stage.getScene().lookup("#openDirectory")).isDisabled());
            fx.run(() -> ((Button) stage.getScene().lookup("#openDirectory")).fire());
            fx.await(
                    "directory scan",
                    () ->
                            stage.getScene().lookup("#directoryProgress") instanceof Label l
                                    && l.getText().contains("Loaded"));
            @SuppressWarnings("unchecked")
            var grid =
                    fx.call(
                            () ->
                                    (DataGrid<String, DirectoryIndex.Row>)
                                            stage.getScene().lookup("#directoryGrid"));
            fx.run(
                    () -> {
                        @SuppressWarnings("unchecked")
                        var category = (ComboBox<String>) stage.getScene().lookup("#directoryKind");
                        category.setValue("DOMAIN");
                    });
            fx.await(
                    "domain grid",
                    () ->
                            grid.stateProperty().get().result() != null
                                    && grid.stateProperty().get().result().rows().stream()
                                            .anyMatch(
                                                    row -> "fx.test".equals(row.model().label())));
            fx.run(
                    () -> {
                        var row =
                                grid.stateProperty().get().result().rows().stream()
                                        .filter(r -> "fx.test".equals(r.model().label()))
                                        .findFirst()
                                        .orElseThrow();
                        assertEquals("fx.test", row.model().label());
                        grid.select(row.key());
                        ((Button) stage.getScene().lookup("#directoryOpen")).fire();
                    });
            fx.await(
                    "domain detail",
                    () ->
                            stage.getScene().lookup("#directoryTitle") instanceof Label l
                                    && "fx.test".equals(l.getText()));
        } finally {
            fx.run(stage::hide);
        }
    }
}
