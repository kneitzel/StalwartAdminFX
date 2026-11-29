package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;
import de.neitzel.net.jmap.stalwart.management.QueuedMessage;

import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

/**
 * Opt-in acceptance of a delayed internal delivery against a private, loopback-only Stalwart
 * server.
 */
@org.junit.jupiter.api.extension.ExtendWith(FixtureTrust.class)
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
@FxTest
class ControlledQueueIT {
    /** Creates the fixture for one queue inspection test. */
    ControlledQueueIT() {}

    /**
     * Checks that a queue-only operator can inspect the held delivery while directory access stays
     * disabled.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param directory isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void queueOnlyOperatorOpensHeldInternalDelivery(FxFixture fx, @TempDir Path directory)
            throws Exception {
        Path fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var keys =
                JsonParser.parseString(Files.readString(fixture.resolve("desktop-keys.json")))
                        .getAsJsonObject();
        var ref =
                JsonParser.parseString(Files.readString(fixture.resolve("queue-ref.json")))
                        .getAsJsonObject();
        String id = ref.get("id").getAsString();
        String domain = ref.get("domain").getAsString();
        URI origin = URI.create(config.get("base_url").getAsString());
        assertEquals("https", origin.getScheme());
        assertEquals("127.0.0.1", origin.getHost());
        var profile =
                new ServerProfile(
                        UUID.randomUUID(),
                        "Queue inspection",
                        "integration",
                        origin,
                        ServerProfile.Method.API_KEY,
                        "");
        new ServerProfiles(directory).save(profile);
        var stage = fx.call(Stage::new);
        Workspace workspace =
                fx.call(
                        () -> {
                            var app =
                                    new Workspace(
                                            stage, new WorkspaceFiles(directory), Locale.ENGLISH);
                            stage.show();
                            ((PasswordField) stage.getScene().lookup("#profileKey"))
                                    .setText(
                                            keys.getAsJsonObject("queue")
                                                    .get("token")
                                                    .getAsString());
                            ((Button) stage.getScene().lookup("#profileConnect")).fire();
                            return app;
                        });
        try {
            fx.await(
                    "authenticated queue permission",
                    () -> !stage.getScene().lookup("#openQueue").isDisabled());
            fx.run(
                    () -> {
                        assertTrue(stage.getScene().lookup("#openDirectory").isDisabled());
                        assertTrue(
                                ((javafx.scene.control.Label)
                                                stage.getScene().lookup("#connectionStatus"))
                                        .getText()
                                        .contains("sysDomainQuery"));
                        ((Button) stage.getScene().lookup("#openQueue")).fire();
                        ((TextField) stage.getScene().lookup("#queueFilter")).setText("@" + domain);
                        ((Button) stage.getScene().lookup("#queueSearch")).fire();
                    });
            fx.await(
                    "real held delivery is in the queue",
                    () -> {
                        var rows =
                                ((TableView<?>) stage.getScene().lookup("#queueMessages"))
                                        .getItems();
                        return rows.stream().anyMatch(row -> ((QueuedMessage) row).id().equals(id));
                    });
            var detail =
                    fx.call(
                            () -> {
                                var table =
                                        (TableView<?>) stage.getScene().lookup("#queueMessages");
                                for (int i = 0; i < table.getItems().size(); i++)
                                    if (((QueuedMessage) table.getItems().get(i)).id().equals(id))
                                        table.getSelectionModel().select(i);
                                ((Button) stage.getScene().lookup("#queueOpen")).fire();
                                var key =
                                        new DockableId(
                                                QueueLocation.message(
                                                        workspace.sessions().current(), id));
                                return (Parent)
                                        workspace
                                                .docking()
                                                .findDockable(key)
                                                .orElseThrow()
                                                .getContent();
                            });
            fx.await(
                    "real recipient envelope and status",
                    () -> {
                        var table = (TableView<?>) detail.lookup("#queueRecipients");
                        if (table.getItems().isEmpty()) return false;
                        var address = table.getColumns().get(0).getCellData(0);
                        var status = table.getColumns().get(1).getCellData(0);
                        return address.toString().endsWith("@" + domain)
                                && !"Unknown".equals(status);
                    });
        } finally {
            fx.run(stage::hide);
        }
    }
}
