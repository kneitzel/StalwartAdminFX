package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;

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

/** Changes and restores the settings singleton on the isolated two-domain acceptance server. */
@org.junit.jupiter.api.extension.ExtendWith(FixtureTrust.class)
@FxTest
@EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
class ControlledDefaultDomainIT {
    /** Creates the fixture for one default-domain administration test. */
    ControlledDefaultDomainIT() {}

    /**
     * Changes the default domain in the desktop, checks the visible mark and restores the original
     * setting.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void changesAndRestoresTheDefaultDomainThroughConfirmedSettings(
            FxFixture fx, @TempDir Path path) throws Exception {
        var fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var credentials =
                JsonParser.parseString(Files.readString(fixture.resolve("write-fixture.json")))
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
                                .setText(credentials.get("key").getAsString());
                        ((Button) stage.getScene().lookup("#profileConnect")).fire();
                    });
            fx.await(
                    "settings access",
                    () -> !((Button) stage.getScene().lookup("#openSettings")).isDisabled());
            fx.run(() -> ((Button) stage.getScene().lookup("#openSettings")).fire());
            var original = credentials.get("original").getAsString();
            var alternate = credentials.get("alternate").getAsString();
            fx.await(
                    "enabled settings",
                    () ->
                            stage.getScene().lookup("#defaultDomainTarget") instanceof ComboBox<?> c
                                    && !c.isDisabled());
            assertTrue(
                    fx.call(
                            () ->
                                    ((Label) stage.getScene().lookup("#defaultDomainOriginal"))
                                            .getText()
                                            .endsWith("fx.test")));
            try {
                change(fx, stage, alternate, "alternate-write.fx.test");
                assertDefaultMark(fx, stage, "fx.test", false);
                assertDefaultMark(fx, stage, "alternate-write.fx.test", true);
            } finally {
                fx.run(() -> ((Button) stage.getScene().lookup("#openSettings")).fire());
                fx.await(
                        "settings visible",
                        () -> stage.getScene().lookup("#defaultDomainOriginal") != null);
                if (fx.call(
                        () ->
                                ((Label) stage.getScene().lookup("#defaultDomainOriginal"))
                                        .getText()
                                        .endsWith("alternate-write.fx.test")))
                    change(fx, stage, original, "fx.test");
            }
        } finally {
            fx.run(stage::hide);
        }
    }

    /**
     * Opens the named domain once the grid has installed its current page, then checks this
     * editor's indicator.
     *
     * @param fx JavaFX test thread adapter
     * @param stage live workbench
     * @param name exact fixture domain name
     * @param expected expected default flag
     * @throws Exception if the remote read or UI transition cannot complete
     */
    @SuppressWarnings("unchecked")
    static void assertDefaultMark(FxFixture fx, Stage stage, String name, boolean expected)
            throws Exception {
        fx.run(() -> ((Button) stage.getScene().lookup("#openDirectory")).fire());
        fx.await(
                "loaded directory",
                () ->
                        stage.getScene().lookup("#directoryProgress") instanceof Label l
                                && l.getText().contains("Loaded"));
        var grid =
                fx.call(
                        () ->
                                (de.neitzel.fx.view.DataGrid<String, DirectoryIndex.Row>)
                                        stage.getScene().lookup("#directoryGrid"));
        fx.run(
                () ->
                        ((ComboBox<String>) stage.getScene().lookup("#directoryKind"))
                                .setValue("DOMAIN"));
        fx.await(
                "domain row",
                () ->
                        grid.stateProperty().get().phase()
                                        == de.neitzel.grid.GridCoordinator.Phase.READY
                                && grid.stateProperty().get().result() != null
                                && grid.stateProperty().get().result().rows().stream()
                                        .anyMatch(row -> name.equals(row.model().label())));
        fx.run(
                () -> {
                    var row =
                            grid.stateProperty().get().result().rows().stream()
                                    .filter(r -> name.equals(r.model().label()))
                                    .findFirst()
                                    .orElseThrow();
                    grid.select(row.key());
                    ((Button) stage.getScene().lookup("#directoryOpen")).fire();
                });
        fx.await(
                "displayed default marker for " + name,
                () ->
                        stage.getScene().getRoot().lookupAll("#directoryTitle").stream()
                                .filter(Label.class::isInstance)
                                .map(Label.class::cast)
                                .filter(title -> name.equals(title.getText()))
                                .anyMatch(
                                        title ->
                                                title.getParent().lookup("#directoryDetails")
                                                                instanceof
                                                                javafx.scene.control.ListView<?>
                                                                        list
                                                        && list.getItems().stream()
                                                                .anyMatch(
                                                                        item ->
                                                                                item
                                                                                                instanceof
                                                                                                DirectoryIndex
                                                                                                                .Detail
                                                                                                        d
                                                                                        && d.label()
                                                                                                .equals(
                                                                                                        "dir.default")
                                                                                        && d.value()
                                                                                                .equals(
                                                                                                        expected
                                                                                                                ? "dir.yes"
                                                                                                                : "dir.no"))));
    }

    /**
     * Selects, confirms and verifies one standard-domain change in the settings editor.
     *
     * @param fx JavaFX test thread adapter
     * @param stage live workbench
     * @param id target registry ID
     * @param expectedName exact DNS name expected from the subsequent read
     * @throws Exception if the server outcome cannot be verified
     */
    @SuppressWarnings("unchecked")
    static void change(FxFixture fx, Stage stage, String id, String expectedName) throws Exception {
        fx.run(
                () -> {
                    var targets =
                            (ComboBox<String>) stage.getScene().lookup("#defaultDomainTarget");
                    assertTrue(targets.getItems().contains(id));
                    targets.setValue(id);
                    var button = (Button) stage.getScene().lookup("#defaultDomainApply");
                    assertTrue(button.isDisabled());
                    ((javafx.scene.control.CheckBox)
                                    stage.getScene().lookup("#defaultDomainConfirm"))
                            .fire();
                    assertFalse(button.isDisabled());
                    button.fire();
                });
        fx.await(
                "acknowledgement and fresh Get for " + expectedName,
                () ->
                        ((Label) stage.getScene().lookup("#defaultDomainStatus"))
                                        .getText()
                                        .contains("confirmed by readback")
                                && ((Label) stage.getScene().lookup("#defaultDomainOriginal"))
                                        .getText()
                                        .equals("Current default domain: " + expectedName));
    }
}
