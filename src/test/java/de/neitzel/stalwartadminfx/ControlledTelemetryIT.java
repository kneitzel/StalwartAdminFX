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
@FxTest
class ControlledTelemetryIT {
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
        System.setProperty("javax.net.ssl.trustStore", p.get("truststore_file").getAsString());
        System.setProperty(
                "javax.net.ssl.trustStorePassword", p.get("truststore_password").getAsString());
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
                            ((TableView<?>) panel.lookup("#telemetryRows"))
                                    .getItems().stream()
                                            .anyMatch(
                                                    record ->
                                                            record instanceof TelemetryRows.Row r
                                                                    && r.measured() != null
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
        } finally {
            fx.run(stage::hide);
        }
    }
}
