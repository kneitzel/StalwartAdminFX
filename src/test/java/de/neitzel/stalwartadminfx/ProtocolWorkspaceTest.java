package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.*;
import de.neitzel.stalwartadminfx.checks.*;
import de.neitzel.stalwartadminfx.checks.protocol.*;

import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.stage.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Exercises creating and running active protocol checks from the Operations tool. */
@FxTest
class ProtocolWorkspaceTest {
    /** Creates the fixture for one Operations workbench test. */
    ProtocolWorkspaceTest() {}

    /**
     * Configures a listener through the desktop and runs the resulting Operations check.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void configureAnEndpointAndRunItInOperations(FxFixture fx, @TempDir Path dir) throws Exception {
        try (var listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var stage = fx.call(Stage::new);
            var operations =
                    fx.call(
                            () -> {
                                var app =
                                        new Workspace(
                                                stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                                stage.show();
                                return (Parent)
                                        app.docking()
                                                .findDockable(new DockableId("operations"))
                                                .orElseThrow()
                                                .getContent();
                            });
            try {
                fx.run(
                        () -> {
                            Platform.runLater(
                                    () -> {
                                        var dialog =
                                                (DialogPane)
                                                        Window.getWindows().stream()
                                                                .filter(
                                                                        w ->
                                                                                w.isShowing()
                                                                                        && w.getScene()
                                                                                                        .getRoot()
                                                                                                instanceof
                                                                                                DialogPane)
                                                                .findFirst()
                                                                .orElseThrow()
                                                                .getScene()
                                                                .getRoot();
                                        ((TextField) dialog.lookup("#probe-name"))
                                                .setText("Single listener");
                                        ((TextField) dialog.lookup("#probe-alias"))
                                                .setText("one-listener");
                                        @SuppressWarnings("unchecked")
                                        var methods =
                                                (ComboBox<ProtocolTarget.Method>)
                                                        dialog.lookup("#probe-method");
                                        methods.setValue(ProtocolTarget.Method.TCP);
                                        ((TextField) dialog.lookup("#probe-host"))
                                                .setText("127.0.0.1");
                                        ((TextField) dialog.lookup("#probe-port"))
                                                .setText(Integer.toString(listener.getLocalPort()));
                                        var save =
                                                dialog.getButtonTypes().stream()
                                                        .filter(
                                                                t ->
                                                                        t.getButtonData()
                                                                                == ButtonBar
                                                                                        .ButtonData
                                                                                        .OK_DONE)
                                                        .findFirst()
                                                        .orElseThrow();
                                        ((Button) dialog.lookupButton(save)).fire();
                                    });
                            ((Button) operations.lookup("#check-add-target")).fire();
                        });
                fx.await(
                        "saved endpoint selected",
                        () -> {
                            var selected =
                                    ((ComboBox<?>) operations.lookup("#check-profile")).getValue();
                            return selected instanceof CheckSession.Profile p
                                    && p.protocol() != null
                                    && !operations.lookup("#start-check").isDisabled();
                        });
                fx.run(() -> ((Button) operations.lookup("#start-check")).fire());
                fx.await(
                        "visible endpoint evidence",
                        () ->
                                ((Label) operations.lookup("#check-details"))
                                        .getText()
                                        .contains("127.0.0.1:" + listener.getLocalPort()));
                assertEquals(1, ProtocolTargets.load(dir).size());
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Checks that a direct MX probe uses the bound server identity and reports the recipient stage.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void directMxUsesBoundServerIdentityAndRecipientStage(FxFixture fx, @TempDir Path dir)
            throws Exception {
        try (var server = new ProfileSessionsTest.Server("liveDeliveryTest")) {
            var contacted = new AtomicBoolean();
            server.server.createContext(
                    "/api/live/delivery/",
                    ex -> {
                        try (ex) {
                            assertEquals(
                                    "/api/live/delivery/owner@example.test",
                                    ex.getRequestURI().getPath());
                            contacted.set(true);
                            ex.getResponseHeaders().add("Content-Type", "text/event-stream");
                            ex.sendResponseHeaders(200, 0);
                            ex.getResponseBody()
                                    .write(
                                            ("event: event\n"
                                                 + "data:"
                                                 + " [{\"type\":\"mxLookupStart\"},{\"type\":\"rcptToError\",\"reason\":\"sensitive-server-text\",\"elapsed\":23},{\"type\":\"completed\"}]\n\n")
                                                    .getBytes(StandardCharsets.UTF_8));
                        }
                    });
            var profile = server.profile();
            new ServerProfiles(dir).save(profile);
            var stage = fx.call(Stage::new);
            var app =
                    fx.call(
                            () -> {
                                var ui =
                                        new Workspace(
                                                stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                                stage.show();
                                ((PasswordField) stage.getScene().lookup("#profileKey"))
                                        .setText("fixtureKey");
                                ((Button) stage.getScene().lookup("#profileConnect")).fire();
                                return ui;
                            });
            try {
                fx.await("bound identity", () -> app.sessions().current() != null);
                int port = server.origin.getPort();
                var service = new SessionProtocolChecks(app.sessions());
                var wrong =
                        new ProtocolTarget(
                                UUID.randomUUID(),
                                "wrong",
                                "wrong",
                                ProtocolTarget.Method.MX_DELIVERY,
                                "127.0.0.1",
                                port,
                                null,
                                UUID.randomUUID(),
                                "owner@example.test",
                                5,
                                0);
                assertEquals(
                        CheckPlan.Finding.NO_MEASUREMENT,
                        service.measure(wrong, Instant.now().plusSeconds(5)).finding());
                assertFalse(contacted.get());
                var target =
                        new ProtocolTarget(
                                UUID.randomUUID(),
                                "MX",
                                "mx",
                                ProtocolTarget.Method.MX_DELIVERY,
                                "127.0.0.1",
                                port,
                                null,
                                profile.id(),
                                "owner@example.test",
                                5,
                                0);
                var step =
                        ProtocolChecks.plan(target, CheckPlan.Point.DESKTOP, service)
                                .steps()
                                .getFirst();
                assertEquals(CheckPlan.Point.SERVER, step.point());
                var result =
                        ((CheckPlan.MeasuredProbe) step.probe())
                                .observe(Instant.now().plusSeconds(5));
                assertEquals(CheckPlan.Finding.FAILED, result.finding());
                assertTrue(result.evidence().contains("rcptToError"));
                assertFalse(result.evidence().contains("sensitive"));
                assertTrue(contacted.get());
            } finally {
                fx.run(stage::hide);
            }
        }
    }
}
