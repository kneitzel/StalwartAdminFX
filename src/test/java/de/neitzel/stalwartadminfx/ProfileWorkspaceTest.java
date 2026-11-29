package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;

import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Exercises the visible profile editor, browser authentication and permission revalidation. */
@FxTest
class ProfileWorkspaceTest {
    /** Creates the fixture for one profile workbench test. */
    ProfileWorkspaceTest() {}

    /**
     * Stage and workspace opened on the test's profile directory.
     *
     * @param stage visible test stage
     * @param workspace workbench attached to the stage
     */
    record Window(Stage stage, Workspace workspace) {}

    /**
     * Opens the workspace and shows its stage on the FX thread.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @return displayed test window
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private Window open(FxFixture fx, Path dir) throws Exception {
        var files = new WorkspaceFiles(dir);
        return fx.call(
                () -> {
                    var stage = new Stage();
                    var workspace = new Workspace(stage, files, Locale.ENGLISH);
                    stage.show();
                    return new Window(stage, workspace);
                });
    }

    /**
     * Waits for a profile control or session transition to reach the required state.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param condition FX-thread predicate that signals completion
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private void await(FxFixture fx, BooleanSupplier condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < until) {
            if (fx.call(condition::getAsBoolean)) return;
            Thread.sleep(20);
        }
        assertTrue(fx.call(condition::getAsBoolean));
    }

    /**
     * Locates a profile control by CSS ID.
     *
     * @param window window containing the workbench under test
     * @param id CSS ID of the requested control
     * @return matching button
     */
    private Button button(Window window, String id) {
        return (Button) window.stage().getScene().lookup("#" + id);
    }

    /**
     * Selects the requested profile and triggers sign-in with the fixture key.
     *
     * @param window window containing the workbench under test
     * @param profile zero-based index in the visible profile selector
     */
    private void login(Window window, int profile) {
        var scene = window.stage().getScene();
        ((ComboBox<?>) scene.lookup("#serverProfiles")).getSelectionModel().select(profile);
        ((PasswordField) scene.lookup("#profileKey")).setText("fixtureKey");
        button(window, "profileConnect").fire();
    }

    /**
     * Creates a profile in the visible editor and checks that its edited settings persist.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void createsAndEditsProfileThroughVisibleDialog(FxFixture fx, @TempDir Path dir)
            throws Exception {
        var window = open(fx, dir);
        javafx.application.Platform.runLater(() -> button(window, "profileAdd").fire());
        await(fx, () -> dialog() != null);
        fx.run(
                () -> {
                    var view = dialog();
                    var save = (Button) view.lookupButton(view.getButtonTypes().getFirst());
                    save.fire();
                    assertTrue(view.getScene().getWindow().isShowing());
                    ((javafx.scene.control.TextField) view.lookup("#profile-name")).setText("Mail");
                    ((javafx.scene.control.TextField) view.lookup("#profile-origin"))
                            .setText("https://example.test");
                    ((javafx.scene.control.TextField) view.lookup("#profile-client"))
                            .setText("registered-client");
                    save.fire();
                });
        await(fx, () -> !button(window, "profileEdit").isDisabled());
        javafx.application.Platform.runLater(() -> button(window, "profileEdit").fire());
        await(fx, () -> dialog() != null);
        fx.run(
                () -> {
                    var view = dialog();
                    assertEquals(
                            "Mail",
                            ((javafx.scene.control.TextField) view.lookup("#profile-name"))
                                    .getText());
                    ((javafx.scene.control.TextField) view.lookup("#profile-name"))
                            .setText("Renamed");
                    ((Button) view.lookupButton(view.getButtonTypes().getFirst())).fire();
                });
        await(
                fx,
                () ->
                        ((ComboBox<?>) window.stage().getScene().lookup("#serverProfiles"))
                                .getValue()
                                .toString()
                                .contains("Renamed"));
        assertEquals("Renamed", new ServerProfiles(dir).all().getFirst().name());
        fx.call(() -> window.workspace.docking().requestMainWindowClose())
                .toCompletableFuture()
                .get(8, TimeUnit.SECONDS);
    }

    /**
     * Checks that a grant without a refresh token can be used until its access token expires.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void browserLoginWithoutRefreshUsesAccessGrantUntilExpiry(FxFixture fx, @TempDir Path dir)
            throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysQueuedMessageQuery")) {
            server.lifetime = 2;
            server.issuedRefresh = null;
            var catalog = new ServerProfiles(dir);
            catalog.save(
                    new ServerProfile(
                            java.util.UUID.randomUUID(),
                            "Mail",
                            "test",
                            server.origin,
                            ServerProfile.Method.OAUTH,
                            "public"));
            var settings = new WorkspaceFiles(dir);
            var secrets = new java.util.concurrent.ConcurrentHashMap<String, String>();
            var window =
                    fx.call(
                            () -> {
                                Stage stage = new Stage();
                                var workspace =
                                        new Workspace(
                                                stage,
                                                settings,
                                                Locale.ENGLISH,
                                                java.util.concurrent.Executors
                                                        .newSingleThreadExecutor(),
                                                ProfileSessionsTest.vault(secrets),
                                                ProfileSessionsTest::approve);
                                stage.show();
                                return new Window(stage, workspace);
                            });
            try {
                fx.run(() -> button(window, "profileConnect").fire());
                await(fx, () -> !button(window, "openQueue").isDisabled());
                await(fx, () -> button(window, "openQueue").isDisabled());
                assertEquals(1, server.tokenRequests.size());
                assertTrue(secrets.isEmpty());
            } finally {
                fx.run(window.stage()::hide);
            }
        }
    }

    /**
     * Finds the currently displayed profile dialog.
     *
     * @return visible dialog pane
     */
    private javafx.scene.control.DialogPane dialog() {
        return javafx.stage.Window.getWindows().stream()
                .map(w -> w.getScene().getRoot())
                .filter(javafx.scene.control.DialogPane.class::isInstance)
                .map(javafx.scene.control.DialogPane.class::cast)
                .findFirst()
                .orElse(null);
    }

    /**
     * Checks restricted tools revalidate permissions when switching profiles and restoring the layout.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void restrictedAreaRevalidatesAfterSwitchAndRestore(FxFixture fx, @TempDir Path dir)
            throws Exception {
        try (var queue = new ProfileSessionsTest.Server("sysQueuedMessageQuery");
                var domains = new ProfileSessionsTest.Server("sysDomainQuery")) {
            var catalog = new ServerProfiles(dir);
            catalog.save(queue.profile());
            catalog.save(domains.profile());
            var window = open(fx, dir);
            fx.run(() -> login(window, 0));
            await(fx, () -> !button(window, "openQueue").isDisabled());
            assertTrue(fx.call(() -> button(window, "openDirectory").isDisabled()));
            fx.run(() -> button(window, "openQueue").fire());
            var id =
                    fx.call(
                            () ->
                                    window
                                            .workspace
                                            .docking()
                                            .layout()
                                            .windows()
                                            .getFirst()
                                            .areas()
                                            .stream()
                                            .flatMap(area -> area.groups().stream())
                                            .flatMap(group -> group.dockableIds().stream())
                                            .filter(key -> key.value().startsWith("server-"))
                                            .findFirst()
                                            .orElseThrow());
            var panel =
                    fx.call(
                            () ->
                                    (Label)
                                            window.workspace
                                                    .docking()
                                                    .findDockable(id)
                                                    .orElseThrow()
                                                    .getContent()
                                                    .lookup("#areaAccess"));
            assertTrue(fx.call(() -> panel.getText().contains("community")));
            fx.run(() -> login(window, 1));
            await(fx, () -> !button(window, "openDirectory").isDisabled());
            assertFalse(fx.call(() -> panel.getText().contains("community")));
            fx.call(() -> window.workspace.docking().requestMainWindowClose())
                    .toCompletableFuture()
                    .get(8, TimeUnit.SECONDS);
            var reopened = open(fx, dir);
            var restored =
                    fx.call(
                            () ->
                                    (Label)
                                            reopened.workspace
                                                    .docking()
                                                    .findDockable(id)
                                                    .orElseThrow()
                                                    .getContent()
                                                    .lookup("#areaAccess"));
            assertFalse(fx.call(() -> restored.getText().contains("community")));
            fx.run(() -> login(reopened, 0));
            await(fx, () -> restored.getText().contains("community"));
            queue.revoked.set(true);
            fx.run(() -> button(reopened, "profileRefresh").fire());
            await(fx, () -> !restored.getText().contains("community"));
            assertTrue(fx.call(() -> button(reopened, "openQueue").isDisabled()));
            fx.call(() -> reopened.workspace.docking().requestMainWindowClose())
                    .toCompletableFuture()
                    .get(8, TimeUnit.SECONDS);
            for (String name : new String[] {"layout.json", "profiles.json"})
                assertFalse(Files.readString(dir.resolve(name)).contains("fixtureKey"));
        }
    }
}
