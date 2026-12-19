package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.CloseResult;
import de.neitzel.fx.docking.DockTarget;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.input.KeyCombination;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises docking, draft preservation, layout recovery and profile-scoped check history. */
@FxTest
class WorkspaceTest {
    /** Creates the fixture for one desktop workspace test. */
    WorkspaceTest() {}

    /** Dockable identifier of the domain notes editor. */
    private static final DockableId NOTE = new DockableId("domain-note");

    /**
     * Shown stage and the workspace owning its dockables.
     *
     * @param stage visible test stage
     * @param app workbench attached to the stage
     */
    record Session(Stage stage, Workspace app) { }

    /**
     * Opens a visible English-language workspace backed by the test directory.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @return session containing the stage and workbench
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private Session open(FxFixture fx, Path dir) throws Exception {
        WorkspaceFiles files = new WorkspaceFiles(dir);
        return fx.call(() -> {
            Stage stage = new Stage();
            Workspace workspace = new Workspace(stage, files, Locale.ENGLISH);
            stage.show();
            return new Session(stage, workspace);
        });
    }

    /**
     * Requests a normal workbench shutdown and waits for a successful close result.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param session workbench session to close
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private void close(FxFixture fx, Session session) throws Exception {
        var closing = fx.call(() -> session.app.docking().requestMainWindowClose());
        assertInstanceOf(CloseResult.Closed.class, await(closing));
    }

    /**
     * Waits up to ten seconds for an asynchronous docking close operation.
     *
     * @param result asynchronous docking close decision
     * @return completed close outcome
     * @throws Exception if the close fails, times out or is interrupted
     */
    private CloseResult await(CompletionStage<CloseResult> result) throws Exception {
        return result.toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    /**
     * Verifies menu placement, live language changes and the About dialog owner.
     * @param fx JavaFX fixture
     * @param dir isolated workspace
     * @throws Exception if the desktop fixture fails
     */
    @Test
    void localizedHelpShowsBuild(FxFixture fx, @TempDir Path dir) throws Exception {
        var window = open(fx, dir);
        fx.run(() -> {
            var bar = (MenuBar) window.stage.getScene().lookup(".menu-bar");
            assertEquals(System.getProperty("os.name").startsWith("Mac"), bar.isUseSystemMenuBar());
            var about = command(window, "about");
            assertEquals("Help", about.getParentMenu().getText());
            command(window, "german").fire();
            assertEquals("Hilfe", about.getParentMenu().getText());
            about.fire();
            var dialog = Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                    .filter(w -> "Über StalwartAdminFX".equals(w.getTitle())).findFirst().orElseThrow();
            assertSame(window.stage, dialog.getOwner());
            assertTrue(((DialogPane) dialog.getScene().getRoot()).getHeaderText().matches("StalwartAdminFX [0-9].*"));
            dialog.close();
        });
        close(fx, window);
    }

    /**
     * Checks initial area and tab counts, including both independent note editors.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void opensFourNamedAreasAndTwoIndependentEditors(FxFixture fx, @TempDir Path dir) throws Exception {
        var window = open(fx, dir);
        fx.run(() -> {
            var areas = window.app.docking().layout().windows().getFirst().areas();
            assertEquals(4, areas.size());
            assertEquals(5, areas.stream().flatMap(area -> area.groups().stream())
                    .mapToInt(group -> group.dockableIds().size()).sum());
        });
        close(fx, window);
    }

    /**
     * Moves and resets a draft editor, then exercises cancellation, saving and discarding on close.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void movingAndResettingKeepDraftUntilUserConsentsToClose(FxFixture fx, @TempDir Path dir) throws Exception {
        var window = open(fx, dir);
        var manager = window.app.docking();
        var field = fx.call(() -> (TextArea) manager.findDockable(NOTE).orElseThrow().getContent().lookup("#draftText"));
        fx.run(() -> {
            field.setText("save only after confirmation");
            assertTrue(manager.findDockable(NOTE).orElseThrow().getTitle().endsWith("*"));
            manager.move(NOTE, DockTarget.floating());
            manager.resetLayout();
            assertSame(field, manager.findDockable(NOTE).orElseThrow().getContent().lookup("#draftText"));
            assertEquals("save only after confirmation", field.getText());
        });
        var cancel = fx.call(() -> manager.requestTabClose(NOTE));
        answer(fx, ButtonBar.ButtonData.CANCEL_CLOSE);
        assertInstanceOf(CloseResult.Vetoed.class, await(cancel));
        assertFalse(Files.exists(dir.resolve("domain-note.txt")));
        assertTrue(fx.call(field::isEditable));

        var save = fx.call(() -> manager.requestTabClose(NOTE));
        answer(fx, ButtonBar.ButtonData.YES);
        assertInstanceOf(CloseResult.Closed.class, await(save));
        assertEquals("save only after confirmation", Files.readString(dir.resolve("domain-note.txt")));
        fx.run(() -> {
            assertTrue(manager.findDockable(NOTE).isEmpty());
            assertFalse(field.accessibleTextProperty().isBound());
            command(window, "domain-note").fire();
            var reopened = (TextArea) manager.findDockable(NOTE).orElseThrow().getContent().lookup("#draftText");
            assertNotSame(field, reopened);
            assertEquals("save only after confirmation", reopened.getText());
            reopened.setText("discard me");
        });
        var discard = fx.call(() -> manager.requestTabClose(NOTE));
        answer(fx, ButtonBar.ButtonData.NO);
        assertInstanceOf(CloseResult.Closed.class, await(discard));
        assertEquals("save only after confirmation", Files.readString(dir.resolve("domain-note.txt")));
        close(fx, window);
    }

    /**
     * Delays the layout write and checks both editors stay locked until shutdown succeeds or rolls back.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void shutdownLocksBothEditorsUntilLayoutWriteCompletes(FxFixture fx, @TempDir Path dir) throws Exception {
        var writes = Executors.newSingleThreadExecutor();
        var allowWrite = new CountDownLatch(1);
        Path storage = dir.resolve("workspace");
        var files = new WorkspaceFiles(storage);
        Session window = fx.call(() -> {
            Stage stage = new Stage();
            Workspace app = new Workspace(stage, files, Locale.ENGLISH, writes);
            stage.show();
            return new Session(stage, app);
        });
        try {
            var manager = window.app.docking();
            var domain = fx.call(() -> (TextArea) manager.findDockable(NOTE).orElseThrow().getContent().lookup("#draftText"));
            var queue = fx.call(() -> (TextArea) manager.findDockable(new DockableId("queue-note"))
                    .orElseThrow().getContent().lookup("#draftText"));
            writes.submit(() -> allowWrite.await(10, TimeUnit.SECONDS));
            fx.run(() -> domain.setText("keep on failure"));
            var pending = fx.call(manager::requestMainWindowClose);
            answer(fx, ButtonBar.ButtonData.NO);
            fx.run(() -> {
                assertFalse(pending.toCompletableFuture().isDone());
                assertFalse(domain.isEditable());
                assertFalse(queue.isEditable());
            });
            Files.createFile(storage);
            allowWrite.countDown();
            assertInstanceOf(CloseResult.Canceled.class, await(pending));
            fx.run(() -> {
                assertTrue(domain.isEditable());
                assertTrue(queue.isEditable());
                assertEquals("keep on failure", domain.getText());
            });
            Files.delete(storage);
            var retry = fx.call(manager::requestMainWindowClose);
            answer(fx, ButtonBar.ButtonData.YES);
            assertInstanceOf(CloseResult.Closed.class, await(retry));
            assertEquals("keep on failure", Files.readString(storage.resolve("domain-note.txt")));
        } finally {
            allowWrite.countDown();
            fx.run(window.stage::hide);
            writes.shutdownNow();
        }
    }

    /**
     * Resolves a main-menu command in the supplied workbench window.
     *
     * @param window window containing the workbench under test
     * @param id CSS ID of the requested control
     * @return matching menu item
     */
    private MenuItem command(Session window, String id) {
        var bar = (MenuBar) ((BorderPane) window.stage.getScene().getRoot()).getTop();
        return bar.getMenus().stream().flatMap(menu -> menu.getItems().stream())
                .filter(item -> id.equals(item.getId())).findFirst().orElseThrow();
    }

    /**
     * Answers the visible close-confirmation dialog with the requested button role.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param answer role of the button to activate
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private void answer(FxFixture fx, ButtonBar.ButtonData answer) throws Exception {
        fx.run(() -> {
            var dialog = Window.getWindows().stream().map(window -> window.getScene().getRoot())
                    .filter(DialogPane.class::isInstance).map(DialogPane.class::cast).findFirst().orElseThrow();
            var button = dialog.getButtonTypes().stream().filter(type -> type.getButtonData() == answer).findFirst().orElseThrow();
            ((Button) dialog.lookupButton(button)).fire();
        });
    }

    /**
     * Checks an unreadable layout survives fallback startup until an explicit reset allows its
     * replacement.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void explicitResetAllowsShutdownToReplaceUnreadableLayout(FxFixture fx, @TempDir Path dir) throws Exception {
        Path layout = dir.resolve("layout.json");
        Files.writeString(layout, "invalid");
        var fallback = open(fx, dir);
        close(fx, fallback);
        assertEquals("invalid", Files.readString(layout));

        var reset = open(fx, dir);
        fx.run(() -> command(reset, "reset.layout").fire());
        close(fx, reset);
        assertNotNull(new WorkspaceFiles(dir).saved());
    }

    /**
     * Checks floating windows retain workspace commands, keyboard shortcuts and language switching.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void floatingEditorProvidesWorkspaceCommandsAndShortcuts(FxFixture fx, @TempDir Path dir) throws Exception {
        var window = open(fx, dir);
        var manager = window.app.docking();
        fx.run(() -> {
            manager.move(NOTE, DockTarget.floating());
            var scene = manager.findDockable(NOTE).orElseThrow().getContent().getScene();
            assertNotSame(window.stage.getScene(), scene);
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var shortcut = scene.getAccelerators().get(KeyCombination.keyCombination("Shortcut+3"));
            assertNotNull(shortcut);
            shortcut.run();
            assertEquals(new DockableId("queue-note"), manager.activeDockable().getId());
            var floating = new Session((Stage) scene.getWindow(), window.app);
            command(floating, "german").fire();
            assertEquals("Layout zurücksetzen", command(window, "reset.layout").getText());
            assertEquals("Layout zurücksetzen", command(floating, "reset.layout").getText());
        });
        close(fx, window);
    }

    /**
     * Reopens persisted manual check history and inspects the last successful stage and observation point.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void manuallyStartedCheckShowsLastSuccessfulStageAndPointAfterRestart(FxFixture fx, @TempDir Path dir) throws Exception {
        var first = open(fx, dir);
        var panel = fx.call(() -> first.app.docking().findDockable(new DockableId("operations")).orElseThrow().getContent());
        fx.await("start control ready", () -> panel.lookup("#start-check") instanceof Button start && !start.isDisabled());
        fx.run(() -> ((Button) panel.lookup("#start-check")).fire());
        fx.await("successful local write check", () ->
                ((javafx.scene.control.Label) panel.lookup("#check-details")).getText().contains("Last success: Write and read back · Desktop"));
        close(fx, first);
        var second = open(fx, dir);
        var reopened = fx.call(() -> second.app.docking().findDockable(new DockableId("operations")).orElseThrow().getContent());
        fx.await("history restored", () ->
                ((javafx.scene.control.Label) reopened.lookup("#check-details")).getText().contains("Last success: Write and read back · Desktop"));
        Files.createDirectories(dir.resolve("runner/checks"));
        Files.writeString(dir.resolve("runner/checks/history.json"), "{invalid-json");
        fx.await("unreadable runner source still shows local results", () ->
                reopened.lookup("#check-runner-source")!=null && reopened.lookup("#check-runner-source").isVisible()
                && ((javafx.scene.control.Label) reopened.lookup("#check-details")).getText().contains("Write and read back")
                && !reopened.lookup("#start-check").isDisabled());
        Files.delete(dir.resolve("runner/checks/history.json"));
        fx.await("runner source repaired", () -> !reopened.lookup("#check-runner-source").isVisible());
        close(fx, second);
    }

    /**
     * Verifies that selecting a profile scopes both its manual run history and its retention limit.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void profileSelectionScopesManualRunHistoryAndRetention(FxFixture fx, @TempDir Path dir) throws Exception {
        Files.createDirectory(dir.resolve("archive"));
        Files.writeString(dir.resolve("check-profiles.json"), """
                [{"id":"565a23c2-65a5-4f0b-92fb-ea121209bae1","name":"Archive","target":"archive","directory":"archive"}]
                """);
        var first = open(fx, dir);
        var panel = fx.call(() -> first.app.docking().findDockable(new DockableId("operations")).orElseThrow().getContent());
        fx.await("profiles loaded", () -> panel.lookup("#check-profile") instanceof javafx.scene.control.ComboBox<?> box
                && box.getItems().size() == 2);
        var profiles = fx.call(() -> (javafx.scene.control.ComboBox<?>) panel.lookup("#check-profile"));
        var days = fx.call(() -> (javafx.scene.control.Spinner<?>) panel.lookup("#check-retention"));
        var start = fx.call(() -> (Button) panel.lookup("#start-check"));
        var details = fx.call(() -> (javafx.scene.control.Label) panel.lookup("#check-details"));
        fx.run(() -> profiles.getSelectionModel().select(1));
        fx.await("archive ready", () -> !start.isDisabled());
        fx.run(start::fire);
        fx.await("archive finished", () -> details.getText().contains("565a23c2-65a5-4f0b-92fb-ea121209bae1"));
        fx.run(days::increment);
        fx.run(() -> profiles.getSelectionModel().select(0));
        fx.await("workspace filtered", () -> !start.isDisabled() && days.getValue().equals(30)
                && details.getText().equals("No check runs yet."));
        fx.run(() -> profiles.getSelectionModel().select(1));
        fx.await("archive retained", () -> !start.isDisabled() && days.getValue().equals(31)
                && details.getText().contains("Last success: Write and read back"));
        Path journal = dir.resolve("checks/history.json");
        Path saved = dir.resolve("checks/before.json");
        Files.move(journal, saved);
        Files.createDirectory(journal);
        try {
            fx.run(days::increment);
            fx.await("failed setting rolled back", () -> days.getValue().equals(31)
                    && panel.lookup("#check-error").isVisible());
        } finally {
            Files.delete(journal);
            Files.move(saved, journal);
        }
        close(fx, first);
    }

    /**
     * Restores user preferences and fits saved bounds to the available screen.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void restoresPreferencesAndFitsRemovedDisplayBounds(FxFixture fx, @TempDir Path dir) throws Exception {
        var first = open(fx, dir);
        fx.run(() -> {
            var manager = first.app.docking();
            manager.move(NOTE, DockTarget.floating(new Rectangle2D(80, 80, 360, 280)));
            assertEquals(2, manager.layout().windows().size());
            command(first, "german").fire();
            command(first, "dark").fire();
            assertEquals("Layout zurücksetzen", command(first, "reset.layout").getText());
            assertTrue(first.stage.getScene().getStylesheets().stream().anyMatch(sheet -> sheet.contains("dark")));
        });
        close(fx, first);
        var data = new WorkspaceFiles(dir);
        var current = data.saved();
        assertNotNull(current);
        var outside = new Rectangle2D(100000, 100000, 800, 500);
        var old = current.layout();
        var moved = old.windows().stream().map(w -> w.main() ? w :
                new de.neitzel.fx.docking.LayoutSnapshot.Window(w.id(), false, outside, w.roots())).toList();
        var changedDisplays = new de.neitzel.fx.docking.LayoutSnapshot(old.version(), moved, old.activeDockableId(),
                old.returnPositions(), old.initialIntents());
        data.saveLayout(new WorkspaceFiles.Saved(changedDisplays, outside, current.language(), current.theme()));
        var second = open(fx, dir);
        fx.run(() -> {
            assertEquals("Layout zurücksetzen", command(second, "reset.layout").getText());
            assertTrue(second.stage.getScene().getStylesheets().stream().anyMatch(sheet -> sheet.contains("dark")));
            assertFalse(Screen.getScreensForRectangle(second.stage.getX(), second.stage.getY(), 100, 100).isEmpty());
            var layout = second.app.docking().layout();
            assertEquals(2, layout.windows().size());
            var floating = layout.windows().stream().filter(w -> !w.main()).findFirst().orElseThrow();
            assertFalse(Screen.getScreensForRectangle(floating.bounds()).isEmpty());
            command(second, "reset.layout").fire();
            assertEquals(1, second.app.docking().layout().windows().size());
        });
        close(fx, second);
    }
}
