package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.*;
import de.neitzel.stalwartadminfx.checks.protocol.*;

import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.*;
import java.util.*;

/**
 * Runs the configured diagnostic plans from the Operations window against the private Stalwart
 * fixture.
 */
@org.junit.jupiter.api.extension.ExtendWith(FixtureTrust.class)
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
@FxTest
class ControlledProtocolIT {
    /** Creates the fixture for one Operations probe test. */
    ControlledProtocolIT() {}

    /**
     * Runs listener, health and authenticated-session checks against the controlled server from
     * Operations.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param directory isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void inspectPrivateListenersHealthAndSessionFromOperations(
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
        UUID id = UUID.randomUUID();
        var profile =
                new ServerProfile(
                        id,
                        "Diagnostic fixture",
                        "internal",
                        origin,
                        ServerProfile.Method.API_KEY,
                        "");
        new ServerProfiles(directory).save(profile);
        var targets = new ArrayList<ProtocolTarget>();
        var methods =
                List.of(
                        ProtocolTarget.Method.SMTPS,
                        ProtocolTarget.Method.IMAPS,
                        ProtocolTarget.Method.HTTPS_LIVE,
                        ProtocolTarget.Method.HTTPS_READY,
                        ProtocolTarget.Method.JMAP_READ);
        for (var method : methods) {
            int port =
                    switch (method) {
                        case SMTPS -> config.get("smtp_port").getAsInt();
                        case IMAPS -> config.get("imap_port").getAsInt();
                        default -> origin.getPort();
                    };
            targets.add(
                    new ProtocolTarget(
                            UUID.randomUUID(),
                            method.name(),
                            method.name().toLowerCase(Locale.ROOT).replace('_', '-'),
                            method,
                            origin.getHost(),
                            port,
                            null,
                            id,
                            null,
                            15,
                            0));
        }
        ProtocolTargets.save(directory, targets);
        Stage stage = fx.call(Stage::new);
        Workspace workspace =
                fx.call(
                        () -> {
                            var app =
                                    new Workspace(
                                            stage, new WorkspaceFiles(directory), Locale.ENGLISH);
                            stage.show();
                            ((PasswordField) stage.getScene().lookup("#profileKey"))
                                    .setText(
                                            keys.getAsJsonObject("directory")
                                                    .get("token")
                                                    .getAsString());
                            ((Button) stage.getScene().lookup("#profileConnect")).fire();
                            return app;
                        });
        try {
            fx.await("authenticated", () -> workspace.sessions().current() != null);
            var operations =
                    fx.call(
                            () ->
                                    (Parent)
                                            workspace
                                                    .docking()
                                                    .findDockable(new DockableId("operations"))
                                                    .orElseThrow()
                                                    .getContent());
            var selector = fx.call(() -> (ComboBox<?>) operations.lookup("#check-profile"));
            fx.await(
                    "protocol targets available",
                    () -> selector.getItems().size() == methods.size() + 1);
            for (int k = 0; k < methods.size(); k++) {
                int index = k + 1;
                fx.run(() -> selector.getSelectionModel().select(index));
                fx.await("run enabled", () -> !operations.lookup("#start-check").isDisabled());
                fx.run(() -> ((Button) operations.lookup("#start-check")).fire());
                String expected =
                        switch (methods.get(k)) {
                            case SMTPS, IMAPS -> "SAN ✓";
                            case HTTPS_LIVE, HTTPS_READY -> "HTTP 200";
                            default -> "x:SystemSettings/get · COMPLETE";
                        };
                fx.await(
                        "controlled protocol observation " + methods.get(k),
                        () ->
                                ((Label) operations.lookup("#check-details"))
                                        .getText()
                                        .contains(expected));
            }
        } finally {
            fx.run(stage::hide);
        }
    }
}
