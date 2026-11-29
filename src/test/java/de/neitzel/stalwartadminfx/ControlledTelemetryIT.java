package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.test.*;
import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot.Source;

import javafx.scene.control.*;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.*;
import java.util.*;

/** Explicit UI integration against a controlled Stalwart 1.2.1 Community file tracer. */
@org.junit.jupiter.api.extension.ExtendWith(FixtureTrust.class)
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
@FxTest
class ControlledTelemetryIT {
    /** Creates the fixture for one Community telemetry test. */
    ControlledTelemetryIT() {}

    /**
     * Checks log timestamps and the unavailable Enterprise sources using an authenticated Community
     * server.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void authenticatedCommunityNodeSuppliesRealLogTimesAndRejectsEnterprise(
            FxFixture fx, @TempDir Path dir) throws Exception {
        var fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var p =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var key =
                JsonParser.parseString(Files.readString(fixture.resolve("telemetry-key.json")))
                        .getAsJsonObject()
                        .get("token")
                        .getAsString();
        var origin = URI.create(p.get("base_url").getAsString());
        assertEquals("https", origin.getScheme());
        assertEquals("127.0.0.1", origin.getHost());
        new ServerProfiles(dir)
                .save(
                        new ServerProfile(
                                UUID.randomUUID(),
                                "Testnode",
                                "local",
                                origin,
                                ServerProfile.Method.API_KEY,
                                ""));
        Stage stage = fx.call(Stage::new);
        var workspace =
                fx.call(
                        () -> {
                            var w = new Workspace(stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                            stage.show();
                            ((PasswordField) stage.getScene().lookup("#profileKey")).setText(key);
                            ((Button) stage.getScene().lookup("#profileConnect")).fire();
                            return w;
                        });
        try {
            fx.await("verified session", () -> workspace.sessions().current() != null);
            var panel = fx.call(() -> TelemetryWorkspaceTest.open(workspace, stage));
            fx.await(
                    "real log file records",
                    () ->
                            TelemetryWorkspaceTest.displayed(panel).stream()
                                            .anyMatch(
                                                    r -> r.measured() != null
                                                                    && r.observed() != null
                                                                    && r.node()
                                                                            .equals(
                                                                                    origin
                                                                                            .toString())
                                                                    && !r.title().isBlank()));
            fx.run(() -> TelemetryWorkspaceTest.source(panel, Source.TRACE));
            fx.await(
                    "community classification",
                    () -> TelemetryWorkspaceTest.status(panel).contains("requires Enterprise"));
            String queueId = JsonParser.parseString(Files.readString(fixture.resolve("queue-m3-ref.json")))
                    .getAsJsonObject().get("id").getAsString();
            fx.run(() -> ((Button) stage.getScene().lookup("#openQueue")).fire());
            fx.await("held queue object", () -> {
                var table = (TableView<?>) stage.getScene().lookup("#queueMessages");
                return table != null && table.getItems().stream().anyMatch(record ->
                        record instanceof de.neitzel.net.jmap.stalwart.management.QueuedMessage message
                                && queueId.equals(message.id()));
            });
            fx.run(() -> {
                var table = (TableView<?>) stage.getScene().lookup("#queueMessages");
                for (int row = 0; row < table.getItems().size(); row++) {
                    var message = (de.neitzel.net.jmap.stalwart.management.QueuedMessage) table.getItems().get(row);
                    if (queueId.equals(message.id())) {
                        table.getSelectionModel().select(row);
                        ((Button) stage.getScene().lookup("#queueOpen")).fire();
                        break;
                    }
                }
            });
            fx.await("message editor has read the original queue object",
                    () -> stage.getScene().lookup("#queueEvents") instanceof Button button && !button.isDisabled());
            fx.run(() -> ((Button) stage.getScene().lookup("#queueEvents")).fire());
            fx.await("this Community log entry belongs to the selected queue ID", () ->
                    TelemetryWorkspaceTest.displayed(panel).stream().anyMatch(row ->
                            row.measured() != null
                                    && row.observed() != null && queueId.equals(row.queue())));
        } finally {
            fx.run(stage::hide);
        }
    }
}
