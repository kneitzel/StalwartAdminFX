package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.test.*;
import de.neitzel.fx.view.DataGrid;
import de.neitzel.net.jmap.stalwart.management.*;
import de.neitzel.stalwartadminfx.DirectoryEditDialog.Action;

import javafx.scene.*;
import javafx.scene.control.*;
import javafx.stage.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.*;
import java.util.*;

/**
 * Operator-path acceptance on a controlled Stalwart 1.2.1 instance using newly generated identities
 * only.
 */
@ExtendWith(FixtureTrust.class)
@FxTest
@EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
class ControlledDirectoryEditIT {
    /** Creates the fixture for one directory editing test. */
    ControlledDirectoryEditIT() {}

    /**
     * Creates a test account through the desktop, locates its cross-domain alias and disables that alias.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void createsAnAccountAndFindsThenDisablesItsForeignDomainAlias(FxFixture fx, @TempDir Path dir)
            throws Exception {
        Path fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var credential =
                JsonParser.parseString(Files.readString(fixture.resolve("directory-edit-key.json")))
                        .getAsJsonObject();
        String token = credential.get("token").getAsString();
        var origin = URI.create(config.get("base_url").getAsString());
        assertEquals("https", origin.getScheme());
        assertEquals("127.0.0.1", origin.getHost());
        String ownDomain = config.get("domain").getAsString();
        String foreignDomain = "alternate-write." + ownDomain;
        new ServerProfiles(dir)
                .save(
                        new ServerProfile(
                                UUID.randomUUID(),
                                "Directory acceptance",
                                "local",
                                origin,
                                ServerProfile.Method.API_KEY,
                                ""));
        var stage = fx.call(Stage::new);
        var app =
                fx.call(
                        () -> {
                            var w = new Workspace(stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                            stage.show();
                            ((PasswordField) stage.getScene().lookup("#profileKey")).setText(token);
                            button(stage.getScene().getRoot(), "profileConnect").fire();
                            return w;
                        });
        String local = "check28-" + UUID.randomUUID().toString().substring(0, 12);
        String alias = "alias-" + local;
        String created = null;
        try {
            fx.await("verified profile", () -> app.sessions().current() != null);
            fx.run(() -> button(stage.getScene().getRoot(), "openDirectory").fire());
            fx.await(
                    "directory data",
                    () ->
                            stage.getScene().lookup("#directoryProgress") instanceof Label l
                                    && l.getText().contains("Loaded"));
            fx.run(() -> button(stage.getScene().getRoot(), "directoryCreate").fire());
            var create = fx.call(ControlledDirectoryEditIT::dialog);
            fx.run(
                    () -> {
                        action(create, Action.USER);
                        setName(create, local);
                        choose(create, ownDomain);
                        button(create, "editStage").fire();
                        button(create, "editApply").fire();
                    });
            var line = verified(fx, create);
            created = line.resultId();
            assertNotNull(created);
            close(fx, create);
            var accountEditor = edit(fx, app, stage, local + "@" + ownDomain);
            fx.run(
                    () -> {
                        action(accountEditor, Action.ALIAS);
                        setName(accountEditor, alias);
                        choose(accountEditor, foreignDomain);
                        button(accountEditor, "editStage").fire();
                        button(accountEditor, "editApply").fire();
                    });
            assertEquals(created, verified(fx, accountEditor).resultId());
            close(fx, accountEditor);
            var aliasEditor = edit(fx, app, stage, alias + "@" + foreignDomain);
            fx.run(
                    () -> {
                        action(aliasEditor, Action.ALIAS);
                        ((CheckBox) aliasEditor.lookup("#editFlag")).setSelected(false);
                        button(aliasEditor, "editStage").fire();
                        button(aliasEditor, "editApply").fire();
                    });
            assertEquals(created, verified(fx, aliasEditor).resultId());
            close(fx, aliasEditor);
            var observed = search(fx, stage, alias + "@" + foreignDomain);
            assertEquals(false, observed.active());
            assertEquals("a:" + created, observed.owner());
            var domainRow = search(fx, stage, foreignDomain, DirectoryIndex.Kind.DOMAIN);
            assertContainsAlias(fx, app, stage, domainRow, observed.key());
            assertContainsAlias(
                    fx, app, stage, search(fx, stage, local + "@" + ownDomain), observed.key());
            assertEquals(
                    observed.domain(),
                    ((de.neitzel.net.jmap.stalwart.directory.DirectoryDomain) domainRow.record())
                            .id());
        } finally {
            try {
                if (created != null) {
                    var c = app.sessions().current();
                    var dirApi =
                            new de.neitzel.net.jmap.stalwart.directory.StalwartDirectory(
                                    c.client(), c.session(), c.accountId(), c.schema());
                    var row =
                            dirApi.accounts()
                                    .get(List.of(created))
                                    .result()
                                    .toCompletableFuture()
                                    .join()
                                    .objects()
                                    .get(created);
                    assertNotNull(row);
                    assertEquals(local, row.name());
                    var clean =
                            new RegistryWriter(
                                            c.client(),
                                            c.session(),
                                            c.accountId(),
                                            c.scopes(),
                                            c.info(),
                                            c.schema())
                                    .destroy(RegistryWriter.Kind.ACCOUNT, created)
                                    .join();
                    assertEquals(RegistryWriteResult.Status.APPLIED, clean.status());
                }
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Resolves a named button within the current dialog.
     *
     * @param root root of the fixture view containing the control
     * @param id CSS ID of the requested control
     * @return matching button
     */
    private static Button button(Parent root, String id) {
        return (Button) root.lookup("#" + id);
    }

    /**
     * Finds the visible directory-edit dialog by its action selector.
     *
     * @return root of the edit dialog
     */
    private static Parent dialog() {
        return Window.getWindows().stream()
                .filter(Window::isShowing)
                .map(w -> w.getScene().getRoot())
                .filter(p -> p.lookup("#editAction") != null)
                .findFirst()
                .orElseThrow();
    }

    /**
     * Closes the stage that owns the edit dialog on the FX thread.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param root root of the fixture view containing the control
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static void close(FxFixture fx, Parent root) throws Exception {
        fx.run(() -> ((Stage) root.getScene().getWindow()).close());
    }

    /**
     * Selects the kind of directory change to stage.
     *
     * @param root root of the fixture view containing the control
     * @param value directory action to stage
     */
    @SuppressWarnings("unchecked")
    private static void action(Parent root, Action value) {
        ((ComboBox<Action>) root.lookup("#editAction")).setValue(value);
    }

    /**
     * Replaces the edit dialog's proposed value.
     *
     * @param root root of the fixture view containing the control
     * @param value value to display in the field
     */
    private static void setName(Parent root, String value) {
        ((TextField) root.lookup("#editValue")).setText(value);
    }

    /**
     * Selects a related directory object by its displayed label.
     *
     * @param root root of the fixture view containing the control
     * @param label display label of the related object
     */
    @SuppressWarnings("unchecked")
    private static void choose(Parent root, String label) {
        var cb = (ComboBox<DirectoryIndex.Row>) root.lookup("#editRelated");
        cb.setValue(
                cb.getItems().stream()
                        .filter(r -> r.label().equals(label))
                        .findFirst()
                        .orElseThrow());
    }

    /**
     * Waits for a write to be confirmed by readback in the edit preview.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param root root of the fixture view containing the control
     * @return first verified plan line
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static DirectoryPlan.Line verified(FxFixture fx, Parent root) throws Exception {
        var list = (ListView<?>) root.lookup("#editPreview");
        try {
            fx.await(
                    "verified write",
                    () ->
                            !list.getItems().isEmpty()
                                    && ((DirectoryPlan.Line) list.getItems().getFirst()).status()
                                            == DirectoryPlan.Status.VERIFIED);
        } catch (AssertionError timeout) {
            throw new AssertionError(
                    fx.call(
                            () ->
                                    ((Label) root.lookup("#editStatus")).getText()
                                            + " "
                                            + list.getItems()),
                    timeout);
        }
        return fx.call(() -> (DirectoryPlan.Line) list.getItems().getFirst());
    }

    /**
     * Searches the visible directory across object kinds.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param stage stage displaying the workbench
     * @param term directory search text
     * @return matching directory row
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static DirectoryIndex.Row search(FxFixture fx, Stage stage, String term)
            throws Exception {
        return search(fx, stage, term, null);
    }

    /**
     * Searches the grid and waits for the requested object kind, if supplied.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param stage stage displaying the workbench
     * @param term directory search text
     * @param kind required object kind, or null to accept a matching row of any kind
     * @return matching directory row
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @SuppressWarnings("unchecked")
    private static DirectoryIndex.Row search(
            FxFixture fx, Stage stage, String term, DirectoryIndex.Kind kind) throws Exception {
        fx.run(
                () -> {
                    button(stage.getScene().getRoot(), "openDirectory").fire();
                    var search = (TextField) stage.getScene().lookup("#directorySearch");
                    search.setText(term);
                    search.fireEvent(new javafx.event.ActionEvent());
                });
        var grid =
                fx.call(
                        () ->
                                (DataGrid<String, DirectoryIndex.Row>)
                                        stage.getScene().lookup("#directoryGrid"));
        fx.await(
                "global directory result",
                () ->
                        ((Label) stage.getScene().lookup("#directoryProgress"))
                                        .getText()
                                        .contains("Loaded")
                                && grid.stateProperty().get().phase()
                                        == de.neitzel.grid.GridCoordinator.Phase.READY
                                && grid.stateProperty().get().result() != null
                                && grid.stateProperty().get().result().rows().stream()
                                        .anyMatch(
                                                r ->
                                                        (kind == null || r.model().kind() == kind)
                                                                && (term.equals(r.model().address())
                                                                        || term.equals(
                                                                                r.model()
                                                                                        .label()))));
        return fx.call(
                () ->
                        grid.stateProperty().get().result().rows().stream()
                                .map(r -> r.model())
                                .filter(
                                        r ->
                                                (kind == null || r.kind() == kind)
                                                        && (term.equals(r.address())
                                                                || term.equals(r.label())))
                                .findFirst()
                                .orElseThrow());
    }

    /**
     * Opens the editor for the chosen directory row.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param app workbench owning the docked tools
     * @param stage stage displaying the workbench
     * @param row directory result to open
     * @return root of the row's detail editor
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @SuppressWarnings("unchecked")
    private static Parent detail(FxFixture fx, Workspace app, Stage stage, DirectoryIndex.Row row)
            throws Exception {
        fx.run(
                () -> {
                    var grid =
                            (DataGrid<String, DirectoryIndex.Row>)
                                    stage.getScene().lookup("#directoryGrid");
                    grid.select(row.key());
                    button(stage.getScene().getRoot(), "directoryOpen").fire();
                });
        var id =
                new de.neitzel.fx.docking.DockableId(
                        DirectoryLocation.object(app.sessions().current(), row.key()));
        fx.await("object editor", () -> app.docking().findDockable(id).isPresent());
        return fx.call(() -> (Parent) app.docking().findDockable(id).orElseThrow().getContent());
    }

    /**
     * Checks that the owner's detail list contains a navigable link to the expected alias.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param app workbench owning the docked tools
     * @param stage stage displaying the workbench
     * @param owner directory row belonging to the alias owner
     * @param aliasKey qualified directory key of the expected alias
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static void assertContainsAlias(
            FxFixture fx, Workspace app, Stage stage, DirectoryIndex.Row owner, String aliasKey)
            throws Exception {
        var view = detail(fx, app, stage, owner);
        fx.await(
                "owner links to alias",
                () ->
                        ((ListView<?>) view.lookup("#directoryDetails"))
                                .getItems().stream()
                                        .anyMatch(
                                                item ->
                                                        item instanceof DirectoryIndex.Detail d
                                                                && aliasKey.equals(d.target())));
    }

    /**
     * Finds an object and opens its edit dialog from the detail view.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param app workbench owning the docked tools
     * @param stage stage displaying the workbench
     * @param term directory search text
     * @return root of the edit dialog
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static Parent edit(FxFixture fx, Workspace app, Stage stage, String term)
            throws Exception {
        var view = detail(fx, app, stage, search(fx, stage, term));
        fx.run(() -> button(view, "directoryEdit").fire());
        return fx.call(ControlledDirectoryEditIT::dialog);
    }
}
