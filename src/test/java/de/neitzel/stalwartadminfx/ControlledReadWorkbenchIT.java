package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.docking.DockTarget;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;
import de.neitzel.fx.view.DataGrid;
import de.neitzel.net.jmap.stalwart.management.QueuedMessage;

import javafx.geometry.Side;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableView;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

/** Read-only qualification through the real desktop profile and directory controls. */
@org.junit.jupiter.api.extension.ExtendWith(FixtureTrust.class)
@FxTest
@EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
class ControlledReadWorkbenchIT {
    /** Creates the fixture for one read-only workbench test. */
    ControlledReadWorkbenchIT() {}

    /**
     * Opens a domain and its queued recipient in separate dock groups on the controlled server.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void readsDomainAndAssociatedQueuedRecipientInSeparateEditorGroups(
            FxFixture fx, @TempDir Path path) throws Exception {
        var fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var credential =
                JsonParser.parseString(Files.readString(fixture.resolve("read-workbench-key.json")))
                        .getAsJsonObject();
        var queueRef =
                JsonParser.parseString(Files.readString(fixture.resolve("queue-ref.json")))
                        .getAsJsonObject();
        String queueId = queueRef.get("id").getAsString();
        String domain = queueRef.get("domain").getAsString();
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
        var targetId = UUID.randomUUID();
        var target = new de.neitzel.stalwartadminfx.checks.protocol.ProtocolTarget(targetId, "MX check", "mx",
                de.neitzel.stalwartadminfx.checks.protocol.ProtocolTarget.Method.DNS_MX, domain,
                53, "127.0.0.1", null, null, 2, 10);
        de.neitzel.stalwartadminfx.checks.protocol.ProtocolTargets.save(path, java.util.List.of(target));
        var stage = fx.call(Stage::new);
        var workspace =
                fx.call(
                        () -> {
                            var app =
                                    new Workspace(stage, new WorkspaceFiles(path), Locale.ENGLISH);
                            stage.show();
                            return app;
                        });
        try {
            fx.run(
                    () -> {
                        ((PasswordField) stage.getScene().lookup("#profileKey"))
                                .setText(credential.get("token").getAsString());
                        ((Button) stage.getScene().lookup("#profileConnect")).fire();
                    });
            fx.await(
                    "profile sign-in",
                    () -> !((Button) stage.getScene().lookup("#openDirectory")).isDisabled());
            fx.run(() -> ((Button) stage.getScene().lookup("#openDirectory")).fire());
            fx.await(
                    "directory scan",
                    () ->
                            stage.getScene().lookup("#directoryProgress") instanceof Label l
                                    && l.getText().contains("Loaded"));
            @SuppressWarnings("unchecked")
            var grid =
                    fx.call(
                            () ->
                                    (DataGrid<String, DirectoryIndex.Row>)
                                            stage.getScene().lookup("#directoryGrid"));
            fx.run(
                    () -> {
                        @SuppressWarnings("unchecked")
                        var category = (ComboBox<String>) stage.getScene().lookup("#directoryKind");
                        category.setValue("DOMAIN");
                    });
            fx.await(
                    "domain grid",
                    () ->
                            grid.stateProperty().get().result() != null
                                    && grid.stateProperty().get().result().rows().stream()
                                            .anyMatch(row -> domain.equals(row.model().label())));
            fx.run(
                    () -> {
                        String coverage =
                                ((Label) stage.getScene().lookup("#directoryProgress")).getText();
                        assertTrue(
                                coverage.contains("Task")
                                        && coverage.contains("Permission missing"),
                                coverage);
                        var row =
                                grid.stateProperty().get().result().rows().stream()
                                        .filter(r -> domain.equals(r.model().label()))
                                        .findFirst()
                                        .orElseThrow();
                        assertEquals(domain, row.model().label());
                        grid.select(row.key());
                        ((Button) stage.getScene().lookup("#directoryOpen")).fire();
                    });
            fx.await(
                    "domain detail",
                    () ->
                            stage.getScene().lookup("#directoryTitle") instanceof Label l
                                    && domain.equals(l.getText()));
            var owner = fx.call(() -> workspace.sessions().current());
            assertFalse(owner.allows("sysTaskQuery"));
            assertFalse(owner.allows("sysTaskGet"));
            assertEquals("community", owner.info().edition().toLowerCase(Locale.ROOT));
            assertTrue(
                    owner.allows("sysQueuedMessageGet") && owner.allows("sysQueuedMessageQuery"));
            var docking = workspace.docking();
            var domainEditor =
                    fx.call(
                            () ->
                                    docking.layout().windows().getFirst().areas().stream()
                                            .flatMap(area -> area.groups().stream())
                                            .flatMap(group -> group.dockableIds().stream())
                                            .filter(key -> DirectoryLocation.matches(key.value()))
                                            .findFirst()
                                            .orElseThrow());
            var directoryContent =
                    fx.call(
                            () ->
                                    (Parent)
                                            docking.findDockable(domainEditor)
                                                    .orElseThrow()
                                                    .getContent());
            fx.run(
                    () -> {
                        var link = (Button) directoryContent.lookup("#directoryQueue");
                        assertNotNull(link, "Domain editor must offer the recipient queue");
                        link.fire();
                    });
            fx.run(() -> ((Button) directoryContent.lookup("#directoryChecks")).fire());
            fx.await("domain selects the matching target", () -> selectedCheck(workspace, targetId));
            var queueKey = new DockableId(QueueLocation.domain(owner, domain));
            fx.await(
                    "scoped queue contains the fixture delivery",
                    () ->
                            docking.findDockable(queueKey)
                                    .map(
                                            tab ->
                                                    ((TableView<?>)
                                                                    tab.getContent()
                                                                            .lookup(
                                                                                    "#queueMessages"))
                                                            .getItems().stream()
                                                                    .anyMatch(
                                                                            row ->
                                                                                    queueId.equals(
                                                                                            ((QueuedMessage)
                                                                                                            row)
                                                                                                    .id())))
                                    .orElse(false));
            var messageKey = new DockableId(QueueLocation.message(owner, queueId));
            fx.run(
                    () -> {
                        var panel = docking.findDockable(queueKey).orElseThrow().getContent();
                        var table = (TableView<?>) panel.lookup("#queueMessages");
                        for (int i = 0; i < table.getItems().size(); i++) {
                            if (queueId.equals(((QueuedMessage) table.getItems().get(i)).id()))
                                table.getSelectionModel().select(i);
                        }
                        ((Button) panel.lookup("#queueOpen")).fire();
                    });
            fx.await(
                    "delivery envelope",
                    () ->
                            docking.findDockable(messageKey)
                                    .map(
                                            tab ->
                                                    ((TableView<?>)
                                                                            tab.getContent()
                                                                                    .lookup(
                                                                                            "#queueRecipients"))
                                                                    .getItems()
                                                                    .size()
                                                            > 0)
                                    .orElse(false));
            fx.run(
                    () -> {
                        var group =
                                docking.layout().windows().getFirst().areas().stream()
                                        .flatMap(area -> area.groups().stream())
                                        .filter(g -> g.dockableIds().contains(domainEditor))
                                        .findFirst()
                                        .orElseThrow();
                        var message = docking.findDockable(messageKey).orElseThrow();
                        docking.activate(domainEditor);
                        docking.move(messageKey, DockTarget.split(group.id(), Side.RIGHT));
                        var menuBar = (MenuBar) stage.getScene().lookup(".menu-bar");
                        menuBar.getMenus().stream()
                                .flatMap(menu -> menu.getItems().stream())
                                .filter(item -> "german".equals(item.getId()))
                                .findFirst()
                                .orElseThrow()
                                .fire();
                        assertSame(message, docking.findDockable(messageKey).orElseThrow());
                        assertSame(
                                directoryContent,
                                docking.findDockable(domainEditor).orElseThrow().getContent());
                        assertEquals(
                                2,
                                docking.layout().windows().getFirst().areas().stream()
                                        .flatMap(area -> area.groups().stream())
                                        .filter(
                                                g ->
                                                        g.dockableIds().contains(messageKey)
                                                                || g.dockableIds()
                                                                        .contains(domainEditor))
                                        .count());
                        var recipients =
                                (TableView<?>) message.getContent().lookup("#queueRecipients");
                        assertTrue(
                                recipients
                                        .getColumns()
                                        .getFirst()
                                        .getCellData(0)
                                        .toString()
                                        .endsWith("@" + domain));
                        assertTrue(directoryContent.lookup("#directoryQueue").isVisible());
                        recipients.getSelectionModel().select(0);
                        var back = (Button) message.getContent().lookup("#queueDirectory");
                        assertNotNull(
                                back, "A recipient can navigate back to its registered domain");
                        assertFalse(back.isDisabled());
                        back.fire();
                        assertTrue(
                                workspace.docking().layout().windows().getFirst().areas().stream()
                                        .flatMap(area -> area.groups().stream())
                                        .anyMatch(
                                                g -> domainEditor.equals(g.selectedDockableId())));
                    });
            fx.run(() -> {
                var tab = docking.findDockable(messageKey).orElseThrow().getContent();
                var picker = (ComboBox<?>) docking.findDockable(new DockableId("operations"))
                        .orElseThrow().getContent().lookup("#check-profile");
                picker.getSelectionModel().selectFirst();
                assertFalse(selectedCheck(workspace, targetId));
                ((Button) tab.lookup("#queueChecks")).fire();
            });
            fx.await("recipient selects the matching target", () -> selectedCheck(workspace, targetId));
        } finally {
            fx.run(stage::hide);
        }
    }
    /**
     * Reads the target selected in the actual docked operations panel.
     *
     * @param workspace workbench containing the operations dock
     * @param id expected check target ID
     * @return whether the visible picker has that target selected
     */
    private static boolean selectedCheck(Workspace workspace, UUID id) {
        var dock = workspace.docking().findDockable(new DockableId("operations"));
        if (dock.isEmpty()) return false;
        var picker = (ComboBox<?>) dock.get().getContent().lookup("#check-profile");
        return picker != null && picker.getValue() instanceof CheckSession.Profile profile && id.equals(profile.id());
    }
}
