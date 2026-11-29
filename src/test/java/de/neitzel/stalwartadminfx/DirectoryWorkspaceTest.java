package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.sun.net.httpserver.HttpExchange;

import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;
import de.neitzel.fx.view.DataGrid;

import javafx.scene.control.*;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPOutputStream;

/** Exercises directory projections, navigation and profile isolation through the desktop workbench. */
@FxTest
class DirectoryWorkspaceTest {
    /** Creates the fixture for one directory workbench test. */
    DirectoryWorkspaceTest() {}

    /**
     * Omits one projected relationship field and checks how its source is reported as incomplete.
     *
     * @param type registry type containing the projected property
     * @param id object whose projection is incomplete
     * @param field projected property to omit from the fixture response
     * @param source expected directory source marked incomplete
     * @throws Exception if the directory fixture or its asynchronous read fails
     */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "x:Account,a,name,ACCOUNT", "x:Account,a,memberGroupIds,ACCOUNT",
        "x:Account,r,delegateIds,ACCOUNT", "x:MailingList,l,name,LIST",
        "x:MailingList,l,recipients,LIST", "x:Account,a,aliasDomain,ACCOUNT",
        "x:Account,a,aliasName,ACCOUNT", "x:Account,a,aliasEnable,ACCOUNT",
        "x:Account,a,aliasUnresolved,ACCOUNT"
    })
    void reportsMissingProjectedRelationshipData(
            String type, String id, String field, String source) throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery");
                var sessions =
                        new ProfileSessions(CredentialVault.memoryOnly(), uri -> {}, () -> {})) {
            serveDirectory(
                    server,
                    true,
                    null,
                    (wire, record) -> {
                        if (!type.equals(wire) || !id.equals(record.get("id").getAsString()))
                            return;
                        if (field.startsWith("alias")) {
                            var alias = record.getAsJsonObject("aliases").getAsJsonObject("0");
                            if ("aliasUnresolved".equals(field)) {
                                alias.addProperty("domainId", "unlisted");
                                return;
                            }
                            alias.remove(
                                    switch (field) {
                                        case "aliasName" -> "name";
                                        case "aliasEnable" -> "enable";
                                        default -> "domainId";
                                    });
                        } else record.remove(field);
                    });
            var owner =
                    sessions.connect(server.profile(), "fixtureKey", false)
                            .get(5, TimeUnit.SECONDS);
            var terminal = new java.util.concurrent.CompletableFuture<DirectoryLoad.State>();
            new DirectoryLoad(
                            sessions,
                            owner,
                            state -> {
                                if (state.done()) terminal.complete(state);
                            })
                    .start();
            var state = terminal.get(7, TimeUnit.SECONDS);
            assertEquals("dir.fields", state.issues().get(source));
            assertNotNull(state.index().row((source.equals("ACCOUNT") ? "a:" : "l:") + id));
        }
    }

    /**
     * Builds the display address from the projected name and primary domain when the server omits it.
     *
     * @throws Exception if the directory fixture or its asynchronous read fails
     */
    @Test
    void missingComputedEmailAddressUsesTheProjectedNameAndPrimaryDomain() throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery");
                var sessions =
                        new ProfileSessions(CredentialVault.memoryOnly(), uri -> {}, () -> {})) {
            serveDirectory(server, true, null, (wire, record) -> record.remove("emailAddress"));
            var owner =
                    sessions.connect(server.profile(), "fixtureKey", false)
                            .get(5, TimeUnit.SECONDS);
            var terminal = new java.util.concurrent.CompletableFuture<DirectoryLoad.State>();
            new DirectoryLoad(
                            sessions,
                            owner,
                            state -> {
                                if (state.done()) terminal.complete(state);
                            })
                    .start();
            var state = terminal.get(7, TimeUnit.SECONDS);
            assertEquals("Alex@municipal.test", state.index().row("a:a").address());
            assertEquals("List@municipal.test", state.index().row("l:l").address());
            assertNull(state.issues().get("ACCOUNT"));
            assertNull(state.issues().get("LIST"));
        }
    }

    /**
     * Follows a stored recipient through a domain alias while preserving independent detail editors.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void navigatesStoredRecipientViaDomainAliasAndRetainsIndependentDetailTabs(
            FxFixture fx, @TempDir Path path) throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery")) {
            serveDirectory(server, false);
            var profiles = new ServerProfiles(path);
            profiles.save(server.profile());
            profiles.save(server.profile());
            var window =
                    fx.call(
                            () -> {
                                var stage = new Stage();
                                var workspace =
                                        new Workspace(
                                                stage, new WorkspaceFiles(path), Locale.ENGLISH);
                                stage.show();
                                return new Window(stage, workspace);
                            });
            try {
                fx.run(
                        () -> {
                            ((PasswordField) window.stage.getScene().lookup("#profileKey"))
                                    .setText("fixtureKey");
                            button(window, "profileConnect").fire();
                        });
                await(fx, () -> !button(window, "openDirectory").isDisabled());
                fx.run(() -> button(window, "openDirectory").fire());
                await(fx, () -> text(window, "directoryProgress").contains("Incomplete"));
                var grid =
                        fx.call(
                                () ->
                                        (DataGrid<?, ?>)
                                                window.stage.getScene().lookup("#directoryGrid"));
                assertNotNull(grid);
                fx.run(
                        () -> {
                            selectKind(window, "ALIAS");
                            grid.setSort(
                                    new de.neitzel.grid.SortKey(
                                            "name", de.neitzel.grid.SortKey.Direction.DESCENDING));
                        });
                await(
                        fx,
                        () ->
                                grid.stateProperty().get().result() != null
                                        && grid.stateProperty().get().result().total().orElse(-1)
                                                == 302);
                assertEquals(50, fx.call(() -> grid.stateProperty().get().result().rows().size()));
                assertTrue(
                        fx.call(
                                () ->
                                        text(window, "directoryProgress")
                                                .contains("Permission missing")));
                fx.run(
                        () -> {
                            ((TextField) window.stage.getScene().lookup("#directorySearch"))
                                    .setText("alias3@foreign.test");
                        });
                await(fx, () -> grid.stateProperty().get().result().rows().size() == 1);
                var disabled =
                        fx.call(
                                () ->
                                        (DirectoryIndex.Row)
                                                grid.stateProperty()
                                                        .get()
                                                        .result()
                                                        .rows()
                                                        .getFirst()
                                                        .model());
                assertEquals(false, disabled.active());
                fx.run(() -> selectKind(window, "ALL"));
                fx.run(
                        () ->
                                ((TextField) window.stage.getScene().lookup("#directorySearch"))
                                        .setText("list@municipal.test"));
                await(
                        fx,
                        () ->
                                grid.stateProperty().get().result() != null
                                        && grid.stateProperty().get().result().rows().size() == 1
                                        && grid.stateProperty()
                                                .get()
                                                .result()
                                                .rows()
                                                .getFirst()
                                                .key()
                                                .equals("l:l"));
                fx.run(
                        () -> {
                            @SuppressWarnings("unchecked")
                            var typed = (DataGrid<String, DirectoryIndex.Row>) grid;
                            typed.select(
                                    typed.stateProperty().get().result().rows().getFirst().key());
                            button(window, "directoryOpen").fire();
                        });
                await(fx, () -> window.stage.getScene().lookup("#directoryDetails") != null);
                @SuppressWarnings("unchecked")
                var details =
                        fx.call(
                                () ->
                                        (ListView<DirectoryIndex.Detail>)
                                                window.stage
                                                        .getScene()
                                                        .lookup("#directoryDetails"));
                fx.run(
                        () -> {
                            var recipient =
                                    details.getItems().stream()
                                            .filter(s -> s.value().equals("Alex@ALT.TEST"))
                                            .findFirst()
                                            .orElseThrow();
                            assertNotNull(recipient.target());
                            details.getSelectionModel().select(recipient);
                            button(window, "directoryFollow").fire();
                        });
                await(fx, () -> text(window, "directoryTitle").contains("Alex"));
                int before = fx.call(() -> countTabs(window));
                openRecord(fx, window, "USER", "Alex", "a:a");
                assertEquals(before, fx.call(() -> countTabs(window)));

                fx.run(
                        () -> {
                            ((ComboBox<?>) window.stage.getScene().lookup("#serverProfiles"))
                                    .getSelectionModel()
                                    .select(1);
                            ((PasswordField) window.stage.getScene().lookup("#profileKey"))
                                    .setText("fixtureKey");
                            button(window, "profileConnect").fire();
                        });
                await(fx, () -> !button(window, "openDirectory").isDisabled());
                openRecord(fx, window, "USER", "Alex", "a:a");
                assertTrue(fx.call(() -> countTabs(window)) > before);
                assertTrue(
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
                                                        .flatMap(a -> a.groups().stream())
                                                        .flatMap(g -> g.dockableIds().stream())
                                                        .count())
                                >= 3);
            } finally {
                fx.run(window.stage::hide);
            }
        }
    }

    /**
     * Checks domain activation, default status, tasks, signing selectors and cross-domain alias ownership.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void domainEditorShowsStandardActivationJobsSelectorsAndForeignOwner(
            FxFixture fx, @TempDir Path path) throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery")) {
            serveDirectory(server, true);
            new ServerProfiles(path).save(server.profile());
            var window =
                    fx.call(
                            () -> {
                                var stage = new Stage();
                                var workspace =
                                        new Workspace(
                                                stage, new WorkspaceFiles(path), Locale.ENGLISH);
                                stage.show();
                                return new Window(stage, workspace);
                            });
            try {
                fx.run(
                        () -> {
                            ((PasswordField) window.stage.getScene().lookup("#profileKey"))
                                    .setText("fixtureKey");
                            button(window, "profileConnect").fire();
                        });
                await(fx, () -> !button(window, "openDirectory").isDisabled());
                openRecord(fx, window, "DOMAIN", "municipal", "d:d");
                var details = fx.call(() -> detailValues(window));
                assertTrue(
                        details.stream()
                                .anyMatch(
                                        v ->
                                                v.label().equals("dir.default")
                                                        && v.value().equals("dir.yes")));
                assertTrue(details.stream().anyMatch(v -> v.value().equals("dir.disabled")));
                assertEquals(2, details.stream().filter(v -> v.label().equals("dir.DKIM")).count());
                assertTrue(details.stream().anyMatch(v -> "t:job".equals(v.target())));
                assertTrue(details.stream().anyMatch(v -> v.label().equals("dir.RESOURCE")));
                openRecord(fx, window, "ALIAS", "alias3@foreign.test", "alias:a:a\u00006");
                var foreign = fx.call(() -> detailValues(window));
                assertTrue(
                        foreign.stream()
                                .anyMatch(
                                        v ->
                                                v.label().equals("dir.foreign")
                                                        && v.value().equals("dir.yes")));
                assertTrue(
                        foreign.stream()
                                .anyMatch(
                                        v ->
                                                v.label().equals("dir.ownerPrimary")
                                                        && v.value()
                                                                .equals("alex@municipal.test")));
                assertTrue(
                        foreign.stream()
                                .anyMatch(
                                        v ->
                                                v.label().equals("dir.domain")
                                                        && "d:foreign".equals(v.target())));
            } finally {
                fx.run(window.stage::hide);
            }
        }
    }

    /**
     * Cancels a blocked directory source and retains rows confirmed by earlier reads.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void cancellingWhileNextSourceIsWaitingKeepsConfirmedDataVisible(
            FxFixture fx, @TempDir Path path) throws Exception {
        var delay =
                new Delay(
                        "x:MailingList/query",
                        new java.util.concurrent.CountDownLatch(1),
                        new java.util.concurrent.CountDownLatch(1));
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery")) {
            serveDirectory(server, true, delay);
            new ServerProfiles(path).save(server.profile());
            var window =
                    fx.call(
                            () -> {
                                var stage = new Stage();
                                var workspace =
                                        new Workspace(
                                                stage, new WorkspaceFiles(path), Locale.GERMAN);
                                stage.show();
                                return new Window(stage, workspace);
                            });
            try {
                fx.run(
                        () -> {
                            ((PasswordField) window.stage.getScene().lookup("#profileKey"))
                                    .setText("fixtureKey");
                            button(window, "profileConnect").fire();
                        });
                await(fx, () -> !button(window, "openDirectory").isDisabled());
                fx.run(() -> button(window, "openDirectory").fire());
                assertTrue(delay.entered().await(5, TimeUnit.SECONDS));
                await(fx, () -> !button(window, "directoryCancel").isDisabled());
                fx.run(() -> button(window, "directoryCancel").fire());
                await(
                        fx,
                        () ->
                                text(window, "directoryProgress").contains("Abgebrochen")
                                        && text(window, "directoryProgress")
                                                .contains("Unvollständig"));
                var grid =
                        fx.call(
                                () ->
                                        (DataGrid<?, ?>)
                                                window.stage.getScene().lookup("#directoryGrid"));
                await(
                        fx,
                        () ->
                                grid.stateProperty().get().result() != null
                                        && grid.stateProperty().get().result().total().orElse(0)
                                                > 300);
            } finally {
                delay.release().countDown();
                fx.run(window.stage::hide);
            }
        }
    }

    /**
     * Delays an old profile's response and checks that it cannot overwrite another profile's editor.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void delayedDomainReadCannotReplaceAnotherProfilesEditorWithTheSameWireId(
            FxFixture fx, @TempDir Path path) throws Exception {
        var delayed = new java.util.concurrent.atomic.AtomicBoolean();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var returned = new java.util.concurrent.CountDownLatch(1);
        try (var first = new ProfileSessionsTest.Server("sysDomainQuery");
                var second = new ProfileSessionsTest.Server("sysDomainQuery")) {
            serveDirectory(
                    first,
                    true,
                    null,
                    (type, record) -> {
                        if ("x:Domain".equals(type) && "d".equals(record.get("id").getAsString())) {
                            record.addProperty("name", "first.test");
                            if (delayed.get()) {
                                entered.countDown();
                                try {
                                    release.await(10, TimeUnit.SECONDS);
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                } finally {
                                    returned.countDown();
                                }
                            }
                        }
                    });
            serveDirectory(
                    second,
                    false,
                    null,
                    (type, record) -> {
                        if ("x:Domain".equals(type) && "d".equals(record.get("id").getAsString()))
                            record.addProperty("name", "second.test");
                    });
            var catalog = new ServerProfiles(path);
            var firstProfile = first.profile();
            var secondProfile = second.profile();
            catalog.save(firstProfile);
            catalog.save(secondProfile);
            var window =
                    fx.call(
                            () -> {
                                var stage = new Stage();
                                var workspace =
                                        new Workspace(
                                                stage, new WorkspaceFiles(path), Locale.ENGLISH);
                                stage.show();
                                return new Window(stage, workspace);
                            });
            try {
                login(fx, window, firstProfile);
                openRecord(fx, window, "DOMAIN", "first.test", "d:d");
                var firstId =
                        fx.call(
                                () ->
                                        new de.neitzel.fx.docking.DockableId(
                                                DirectoryLocation.object(
                                                        window.workspace.sessions().current(),
                                                        "d:d")));
                fx.run(
                        () -> {
                            delayed.set(true);
                            button(window, "openDirectory").fire();
                            button(window, "directoryRefresh").fire();
                        });
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                login(fx, window, secondProfile);
                openRecord(fx, window, "DOMAIN", "second.test", "d:d");
                var secondId =
                        fx.call(
                                () ->
                                        new de.neitzel.fx.docking.DockableId(
                                                DirectoryLocation.object(
                                                        window.workspace.sessions().current(),
                                                        "d:d")));
                assertNotEquals(firstId, secondId);
                release.countDown();
                assertTrue(returned.await(5, TimeUnit.SECONDS));
                fx.run(
                        () -> {
                            var docking = window.workspace.docking();
                            var old = docking.findDockable(firstId).orElseThrow().getContent();
                            var active = docking.findDockable(secondId).orElseThrow().getContent();
                            assertNull(old.lookup("#directoryDetails"));
                            assertNotNull(old.lookup("#areaAccess"));
                            assertEquals(
                                    "second.test",
                                    ((Label) active.lookup("#directoryTitle")).getText());
                            button(window, "openDirectory").fire();
                            var status = text(window, "directoryProgress");
                            assertTrue(
                                    status.contains("Task")
                                            && status.contains("Permission missing"),
                                    status);
                        });
            } finally {
                release.countDown();
                fx.run(window.stage::hide);
            }
        }
    }

    /**
     * Selects the profile, signs in with the fixture key and waits for directory access.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param window window containing the workbench under test
     * @param profile server profile to authenticate
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static void login(FxFixture fx, Window window, ServerProfile profile) throws Exception {
        fx.run(
                () -> {
                    @SuppressWarnings("unchecked")
                    var profiles =
                            (ComboBox<ServerProfile>)
                                    window.stage.getScene().lookup("#serverProfiles");
                    profiles.setValue(profile);
                    ((PasswordField) window.stage.getScene().lookup("#profileKey"))
                            .setText("fixtureKey");
                    button(window, "profileConnect").fire();
                });
        await(
                fx,
                () ->
                        !button(window, "openDirectory").isDisabled()
                                && window.workspace
                                        .sessions()
                                        .current()
                                        .profile()
                                        .id()
                                        .equals(profile.id()));
    }

    /**
     * Takes a snapshot of the rows currently displayed in the directory editor.
     *
     * @param window window containing the workbench under test
     * @return displayed detail rows
     */
    private static List<DirectoryIndex.Detail> detailValues(Window window) {
        @SuppressWarnings("unchecked")
        var list =
                (ListView<DirectoryIndex.Detail>)
                        window.stage.getScene().lookup("#directoryDetails");
        return List.copyOf(list.getItems());
    }

    /**
     * Counts docked tabs across all windows and groups.
     *
     * @param w window containing the directory workbench
     * @return number of dockables in the saved layout model
     */
    private static int countTabs(Window w) {
        return w.workspace.docking().layout().windows().stream()
                .flatMap(win -> win.areas().stream())
                .flatMap(area -> area.groups().stream())
                .mapToInt(group -> group.dockableIds().size())
                .sum();
    }

    /**
     * Selects the directory kind filter used by the next search.
     *
     * @param window window containing the workbench under test
     * @param kind directory object kind to select
     */
    private static void selectKind(Window window, String kind) {
        @SuppressWarnings("unchecked")
        var box = (ComboBox<String>) window.stage.getScene().lookup("#directoryKind");
        box.setValue(kind);
    }

    /**
     * Opens a record only after the filtered grid returns its expected key.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param window window containing the workbench under test
     * @param kind directory object kind to select
     * @param term directory search text
     * @param key expected key of the single filtered grid row
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static void openRecord(
            FxFixture fx, Window window, String kind, String term, String key) throws Exception {
        fx.run(() -> button(window, "openDirectory").fire());
        await(fx, () -> window.stage.getScene().lookup("#directoryGrid") != null);
        @SuppressWarnings("unchecked")
        var grid =
                fx.call(
                        () ->
                                (DataGrid<String, DirectoryIndex.Row>)
                                        window.stage.getScene().lookup("#directoryGrid"));
        fx.run(
                () -> {
                    selectKind(window, kind);
                    var search = (TextField) window.stage.getScene().lookup("#directorySearch");
                    search.setText(term);
                    search.fireEvent(new javafx.event.ActionEvent());
                });
        await(
                fx,
                () ->
                        grid.stateProperty().get().phase() == de.neitzel.grid.GridCoordinator.Phase.READY
                                && grid.stateProperty().get().result() != null
                                && grid.stateProperty().get().result().rows().size() == 1
                                && grid.stateProperty()
                                        .get()
                                        .result()
                                        .rows()
                                        .getFirst()
                                        .key()
                                        .equals(key)
                                && text(window, "directoryProgress").contains("Loaded"));
        fx.run(
                () -> {
                    grid.select(key);
                    button(window, "directoryOpen").fire();
                });
        await(fx, () -> window.stage.getScene().lookup("#directoryDetails") != null);
    }

    /**
     * Visible stage and workbench sharing the fixture's directory session.
     *
     * @param stage visible test stage
     * @param workspace workbench attached to the stage
     */
    private record Window(Stage stage, Workspace workspace) {}

    /**
     * Finds a button in the directory workbench by CSS ID.
     *
     * @param w window containing the directory workbench
     * @param id CSS ID of the requested control
     * @return matching button
     */
    private static Button button(Window w, String id) {
        return (Button) w.stage.getScene().lookup("#" + id);
    }

    /**
     * Reads a label in the workbench, tolerating views in which the label is absent.
     *
     * @param w window containing the directory workbench
     * @param id CSS ID of the requested control
     * @return label text, or an empty string for a missing label
     */
    private static String text(Window w, String id) {
        var n = w.stage.getScene().lookup("#" + id);
        return n instanceof Label l ? l.getText() : "";
    }

    /**
     * Polls the supplied condition on the FX thread until it succeeds or the test deadline elapses.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param condition FX-thread predicate that signals completion
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    private static void await(FxFixture fx, BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < end) {
            if (fx.call(condition::getAsBoolean)) return;
            Thread.sleep(25);
        }
        fail("Timed out waiting for directory UI");
    }

    /**
     * Synchronization point that holds one JMAP method until the test releases it.
     *
     * @param method JMAP method to suspend
     * @param entered signals that the request reached the server
     * @param release allows the server to return the response
     */
    private record Delay(
            String method,
            java.util.concurrent.CountDownLatch entered,
            java.util.concurrent.CountDownLatch release) {}

    /**
     * Serves the loopback directory with the requested task visibility.
     *
     * @param s loopback Stalwart server exposing the directory
     * @param tasks whether the fixture exposes the task source
     * @throws Exception if the loopback directory fixture cannot be installed
     */
    private static void serveDirectory(ProfileSessionsTest.Server s, boolean tasks)
            throws Exception {
        serveDirectory(s, tasks, null);
    }

    /**
     * Serves the loopback directory and optionally blocks one method for a cancellation or profile-switch
     * test.
     *
     * @param s loopback Stalwart server exposing the directory
     * @param tasks whether the fixture exposes the task source
     * @param delay optional method barrier for holding a read in flight
     * @throws Exception if the loopback directory fixture cannot be installed
     */
    private static void serveDirectory(ProfileSessionsTest.Server s, boolean tasks, Delay delay)
            throws Exception {
        serveDirectory(s, tasks, delay, (type, record) -> {});
    }

    /**
     * Serves directory rows after applying the test's projection adjustment to each response object.
     *
     * @param s loopback Stalwart server exposing the directory
     * @param tasks whether the fixture exposes the task source
     * @param delay optional method barrier for holding a read in flight
     * @param projection adjustment to apply to a registry row before serialization
     * @throws Exception if the loopback directory fixture cannot be installed
     */
    private static void serveDirectory(
            ProfileSessionsTest.Server s,
            boolean tasks,
            Delay delay,
            java.util.function.BiConsumer<String, JsonObject> projection)
            throws Exception {
        var gson = new Gson();
        var domain =
                Map.of(
                        "id",
                        "d",
                        "name",
                        "municipal.test",
                        "enable",
                        false,
                        "aliases",
                        Map.of("alt.test", true));
        var aliases = new LinkedHashMap<String, Object>();
        for (int i = 0; i < 302; i++)
            aliases.put(
                    "" + (2 * i),
                    Map.of(
                            "name",
                            "alias" + i,
                            "enable",
                            i != 3,
                            "domainId",
                            i == 3 ? "foreign" : "d"));
        var rows =
                Map.<String, List<Map<String, Object>>>of(
                        "x:Domain",
                                List.of(
                                        domain,
                                        Map.of(
                                                "id",
                                                "foreign",
                                                "name",
                                                "foreign.test",
                                                "enable",
                                                true,
                                                "aliases",
                                                Map.of())),
                        "x:Account",
                                List.of(
                                        Map.of(
                                                "id",
                                                "a",
                                                "@type",
                                                "User",
                                                "name",
                                                "Alex",
                                                "emailAddress",
                                                "alex@municipal.test",
                                                "domainId",
                                                "d",
                                                "aliases",
                                                aliases,
                                                "memberGroupIds",
                                                Map.of()),
                                        Map.of(
                                                "id",
                                                "r",
                                                "@type",
                                                "Resource",
                                                "name",
                                                "Meeting",
                                                "domainId",
                                                "d",
                                                "aliases",
                                                Map.of(),
                                                "kind",
                                                "room",
                                                "delegateIds",
                                                Map.of()),
                                        Map.of(
                                                "id",
                                                "g",
                                                "@type",
                                                "Group",
                                                "name",
                                                "Team",
                                                "domainId",
                                                "d",
                                                "aliases",
                                                Map.of())),
                        "x:MailingList",
                                List.of(
                                        Map.of(
                                                "id",
                                                "l",
                                                "name",
                                                "List",
                                                "emailAddress",
                                                "list@municipal.test",
                                                "domainId",
                                                "d",
                                                "aliases",
                                                Map.of(),
                                                "recipients",
                                                Map.of("Alex@ALT.TEST", true))),
                        "x:DkimSignature",
                                List.of(
                                        Map.of(
                                                "id",
                                                "k",
                                                "selector",
                                                "primary",
                                                "@type",
                                                "Dkim1RsaSha256",
                                                "domainId",
                                                "d"),
                                        Map.of(
                                                "id",
                                                "k2",
                                                "selector",
                                                "next",
                                                "@type",
                                                "Dkim2MlDsa44",
                                                "domainId",
                                                "d")),
                        "x:Task",
                                List.of(
                                        Map.of(
                                                "id",
                                                "job",
                                                "@type",
                                                "DkimManagement",
                                                "domainId",
                                                "d",
                                                "status",
                                                Map.of(
                                                        "@type",
                                                        "Retry",
                                                        "failureReason",
                                                        "Transient",
                                                        "attemptNumber",
                                                        2))),
                        "x:SystemSettings",
                                List.of(Map.of("id", "singleton", "defaultDomainId", "d")));
        var fields = new JsonObject();
        var schemas = new JsonObject();
        rows.forEach(
                (type, list) -> {
                    var properties = new JsonObject();
                    list.forEach(
                            item ->
                                    item.keySet()
                                            .forEach(k -> properties.add(k, new JsonObject())));
                    JsonObject object = new JsonObject();
                    object.add("properties", properties);
                    fields.add(type, object);
                    schemas.add(type, gson.toJsonTree(Map.of("schemaName", type)));
                });
        fields.add(
                "x:EmailAlias", gson.toJsonTree(Map.of("properties", Map.of("enable", Map.of()))));
        schemas.add("x:EmailAlias", gson.toJsonTree(Map.of("schemaName", "x:EmailAlias")));
        var bytes = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(bytes)) {
            out.write(
                    gson.toJson(Map.of("objects", Map.of(), "schemas", schemas, "fields", fields))
                            .getBytes(StandardCharsets.UTF_8));
        }
        byte[] zip = bytes.toByteArray();
        String hash =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(MessageDigest.getInstance("SHA-256").digest(zip));
        s.server.createContext(
                "/api/schema",
                e -> {
                    try (e) {
                        if (e.getRequestURI().getPath().equals("/api/schema")) {
                            e.getResponseHeaders().add("Location", "/api/schema/" + hash);
                            e.sendResponseHeaders(302, -1);
                        } else {
                            e.getResponseHeaders().add("Content-Encoding", "gzip");
                            e.sendResponseHeaders(200, zip.length);
                            e.getResponseBody().write(zip);
                        }
                    }
                });
        List<String> perms = new ArrayList<>();
        rows.keySet()
                .forEach(
                        k -> {
                            if (!tasks && k.equals("x:Task")) return;
                            perms.add("sys" + k.substring(2) + "Query");
                            perms.add("sys" + k.substring(2) + "Get");
                        });
        s.server.createContext(
                "/api/account",
                e ->
                        send(
                                e,
                                gson.toJson(
                                        Map.of(
                                                "permissions",
                                                perms,
                                                "edition",
                                                "community",
                                                "locale",
                                                "en"))));
        s.server.createContext(
                "/jmap/",
                e -> {
                    var call =
                            JsonParser.parseString(
                                            new String(
                                                    e.getRequestBody().readAllBytes(),
                                                    StandardCharsets.UTF_8))
                                    .getAsJsonObject()
                                    .getAsJsonArray("methodCalls")
                                    .get(0)
                                    .getAsJsonArray();
                    if (delay != null && delay.method().equals(call.get(0).getAsString())) {
                        delay.entered().countDown();
                        try {
                            delay.release().await(7, TimeUnit.SECONDS);
                        } catch (InterruptedException e1) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    var parts = call.get(0).getAsString().split("/");
                    var args = call.get(1).getAsJsonObject();
                    var data = new LinkedHashMap<String, Object>();
                    data.put("accountId", "a");
                    if (parts[1].equals("query")) {
                        int pos = args.get("position").getAsInt();
                        var ids =
                                rows.get(parts[0]).stream()
                                        .skip(pos)
                                        .limit(2)
                                        .map(i -> i.get("id"))
                                        .toList();
                        data.put("position", pos);
                        data.put("ids", ids);
                    } else {
                        var ids =
                                args.getAsJsonArray("ids").asList().stream()
                                        .map(JsonElement::getAsString)
                                        .toList();
                        data.put(
                                "list",
                                rows.get(parts[0]).stream()
                                        .filter(r -> ids.contains(r.get("id")))
                                        .map(
                                                r -> {
                                                    var item = gson.toJsonTree(r).getAsJsonObject();
                                                    projection.accept(parts[0], item);
                                                    return item;
                                                })
                                        .toList());
                        data.put("notFound", List.of());
                    }
                    send(
                            e,
                            gson.toJson(
                                    Map.of(
                                            "sessionState",
                                            "s",
                                            "methodResponses",
                                            List.of(
                                                    List.of(
                                                            call.get(0).getAsString(),
                                                            data,
                                                            call.get(2).getAsString())))));
                });
    }

    /**
     * Writes the fixture response to the requesting HTTP client.
     *
     * @param e incoming HTTP exchange
     * @param data response body sent by the directory fixture
     * @throws IOException if the HTTP response cannot be written
     */
    private static void send(HttpExchange e, String data) throws IOException {
        try (e) {
            var b = data.getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, b.length);
            e.getResponseBody().write(b);
        }
    }
}
