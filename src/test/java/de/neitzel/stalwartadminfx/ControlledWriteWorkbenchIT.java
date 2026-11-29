package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;

import de.neitzel.fx.test.*;

import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.stage.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Exercises both write workflows against uniquely seeded objects on the controlled 1.2.1 VM. */
@ExtendWith(FixtureTrust.class)
@FxTest
@EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
@EnabledIfEnvironmentVariable(named = "STALWART_M2_WRITE", matches = "1")
class ControlledWriteWorkbenchIT {
    /** Creates the fixture for one write workbench test. */
    ControlledWriteWorkbenchIT() {}

    /**
     * Checks the default-domain guard, a partial pass and explicit resumption for the disposable
     * fixture domain.
     *
     * @param fx JavaFX test thread adapter
     * @param path isolated workbench state directory
     * @throws Exception if fixture or UI operations cannot complete
     */
    @Test
    void protectsNewDefaultAndResumesExplicitDeletionOfTheOtherDomain(
            FxFixture fx, @TempDir Path path) throws Exception {
        var fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var source =
                JsonParser.parseString(Files.readString(fixture.resolve("m2-write.json")))
                        .getAsJsonObject();
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var origin = URI.create(config.get("base_url").getAsString());
        assertEquals("https", origin.getScheme());
        assertEquals("127.0.0.1", origin.getHost());
        assertTrue(source.get("seeded").getAsBoolean());
        var prefix = source.get("prefix").getAsString();
        assertTrue(prefix.matches("m2-[0-9a-f]{8}"));
        var protectedName = prefix + "-protected.fx.test";
        var targetName = prefix + "-remove.fx.test";
        assertEquals(protectedName, source.get("protectedName").getAsString());
        assertEquals(targetName, source.get("targetName").getAsString());
        new ServerProfiles(path)
                .save(
                        new ServerProfile(
                                UUID.randomUUID(),
                                "M2 fixture",
                                "m2",
                                origin,
                                ServerProfile.Method.API_KEY,
                                ""));
        var stage = fx.call(Stage::new);
        var workspace =
                fx.call(
                        () -> {
                            var app =
                                    new Workspace(stage, new WorkspaceFiles(path), Locale.ENGLISH);
                            stage.show();
                            return app;
                        });
        var original = source.get("original").getAsString();
        var alternate = source.get("protected").getAsString();
        try {
            fx.run(
                    () -> {
                        ((PasswordField) stage.getScene().lookup("#profileKey"))
                                .setText(source.get("key").getAsString());
                        button(stage, "profileConnect").fire();
                    });
            fx.await("limited writer", () -> !button(stage, "openSettings").isDisabled());
            var owner = fx.call(() -> workspace.sessions().current());
            assertTrue(owner.allows("sysDomainDestroy"));
            assertFalse(owner.allows("sysDomainCreate"));
            assertEquals("community", owner.info().edition().toLowerCase(Locale.ROOT));
            assertTrue(owner.schema().qualifiedForWrites());
            settings(fx, stage);
            ControlledDefaultDomainIT.change(fx, stage, alternate, protectedName);
            try {
                ControlledDefaultDomainIT.assertDefaultMark(fx, stage, "fx.test", false);
                ControlledDefaultDomainIT.assertDefaultMark(fx, stage, protectedName, true);
                var protectedWindow = preview(fx, stage, protectedName);
                await(
                        fx,
                        "protected default",
                        () ->
                                label(protectedWindow, "deletionReport")
                                        .contains("Changes are blocked"));
                assertTrue(fx.call(() -> button(protectedWindow, "deletionStart").isDisabled()));
                fx.run(protectedWindow::close);
                ControlledDefaultDomainIT.assertDefaultMark(fx, stage, targetName, false);
                var window = preview(fx, stage, targetName);
                await(fx, "fully read preview", () -> !button(window, "deletionAll").isDisabled());
                var rows = fx.call(() -> rows(window));
                var initial = fx.call(() -> List.copyOf(rows.getItems()));
                assertEquals(
                        1,
                        initial.stream()
                                .filter(r -> r.step().effect() == DeletionPlan.Effect.ALIAS)
                                .count());
                assertEquals(
                        1,
                        initial.stream()
                                .filter(r -> r.step().effect() == DeletionPlan.Effect.MEMBERSHIP)
                                .count());
                assertOwned(initial, source);
                assertTrue(initial.getLast().step().domain());
                assertFalse(initial.getLast().markable());
                assertTrue(initial.getLast().selected());
                fx.run(
                        () -> {
                            var alias =
                                    initial.stream()
                                            .filter(
                                                    r ->
                                                            r.step().effect()
                                                                    == DeletionPlan.Effect.ALIAS)
                                            .findFirst()
                                            .orElseThrow();
                            rows.scrollTo(alias);
                            rows.applyCss();
                            rows.layout();
                            var button =
                                    rows.lookupAll(".check-box").stream()
                                            .map(CheckBox.class::cast)
                                            .filter(
                                                    b ->
                                                            b.getAccessibleText() != null
                                                                    && b.getAccessibleText()
                                                                            .contains(
                                                                                    alias.step()
                                                                                            .label()))
                                            .findFirst()
                                            .orElseThrow();
                            button.fire();
                            button(window, "deletionStart").fire();
                        });
                await(
                        fx,
                        "partial pass finished",
                        () ->
                                !button(window, "deletionRead").isDisabled()
                                        && !label(window, "deletionReport")
                                                .contains("Review and select")
                                        && !label(window, "deletionReport")
                                                .contains("Processing selected"));
                assertTrue(
                        fx.call(
                                () ->
                                        rows.getItems().stream()
                                                .anyMatch(
                                                        r ->
                                                                r.step().effect()
                                                                                == DeletionPlan
                                                                                        .Effect
                                                                                        .ALIAS
                                                                        && r.status()
                                                                                == DomainDeletion
                                                                                        .Status
                                                                                        .DONE)),
                        () -> "Alias not completed: " + diagnostic(fx, window));
                assertEquals(
                        1,
                        fx.call(
                                () ->
                                        rows.getItems().stream()
                                                .filter(
                                                        r ->
                                                                r.status()
                                                                        == DomainDeletion.Status
                                                                                .DONE)
                                                .count()));
                assertTrue(
                        fx.call(
                                () ->
                                        rows.getItems().getLast().status()
                                                == DomainDeletion.Status.OPEN));
                fx.run(window::close);
                var resumed = preview(fx, stage, targetName);
                await(
                        fx,
                        "confirmed history after reopening",
                        () ->
                                !button(resumed, "deletionAll").isDisabled()
                                        && rows(resumed).getItems().stream()
                                                .anyMatch(
                                                        r ->
                                                                r.status()
                                                                        == DomainDeletion.Status
                                                                                .DONE));
                fx.run(
                        () -> {
                            assertOwned(List.copyOf(rows(resumed).getItems()), source);
                            button(resumed, "deletionAll").fire();
                            button(resumed, "deletionStart").fire();
                        });
                await(
                        fx,
                        "final readback",
                        () ->
                                !button(resumed, "deletionRead").isDisabled()
                                        && !label(resumed, "deletionReport")
                                                .contains("Processing selected"));
                assertTrue(
                        fx.call(() -> label(resumed, "deletionReport").contains("Pass finished")),
                        () -> "Pass ended with " + diagnostic(fx, resumed));
                assertTrue(
                        fx.call(
                                () ->
                                        rows(resumed).getItems().stream()
                                                .filter(r -> r.step().writable())
                                                .allMatch(
                                                        r ->
                                                                r.status()
                                                                        == DomainDeletion.Status
                                                                                .DONE)));
                fx.run(resumed::close);
            } finally {
                settings(fx, stage);
                String actual = fx.call(() -> label(stage, "defaultDomainOriginal"));
                if (actual.endsWith(protectedName))
                    ControlledDefaultDomainIT.change(fx, stage, original, "fx.test");
            }
        } finally {
            fx.run(stage::hide);
        }
    }

    /**
     * Verifies every writable preview row against the independently seeded manifest before using
     * the selection controls. Newly appearing keys or relationships require operator inspection.
     *
     * @param rows displayed preview or resumed history
     * @param source fixture ownership manifest containing both exact automatic DKIM selectors
     */
    private static void assertOwned(List<DomainDeletion.Row> rows, JsonObject source) {
        var signatures = source.getAsJsonObject("ownedDkim").getAsJsonObject("target").keySet();
        assertEquals(2, signatures.size());
        var keys = new HashSet<String>();
        var group = source.get("group").getAsString();
        for (var row : rows) {
            var step = row.step();
            if (!step.writable()) continue;
            switch (step.effect()) {
                case ALIAS -> {
                    assertEquals(source.get("aliasOwner").getAsString(), step.id());
                    assertEquals("0", step.key());
                }
                case MEMBERSHIP -> {
                    assertEquals(source.get("member").getAsString(), step.id());
                    assertEquals(group, step.key());
                }
                case DESTROY -> {
                    switch (step.kind()) {
                        case ACCOUNT -> assertEquals(group, step.id());
                        case DOMAIN -> assertEquals(source.get("target").getAsString(), step.id());
                        case DKIM -> assertTrue(keys.add(step.id()));
                        default -> fail("Unexpected owned object kind: " + step.kind());
                    }
                }
                default -> fail("Unexpected writable effect: " + step.effect());
            }
        }
        assertEquals(signatures, keys);
    }

    /**
     * Opens the settings editor and waits for its loaded controls.
     *
     * @param fx JavaFX test thread adapter
     * @param stage live workbench
     * @throws Exception if the settings do not load
     */
    private static void settings(FxFixture fx, Stage stage) throws Exception {
        fx.run(() -> button(stage, "openSettings").fire());
        fx.await(
                "settings baseline",
                () ->
                        stage.getScene().lookup("#defaultDomainTarget") instanceof ComboBox<?> c
                                && !c.isDisabled());
    }

    /**
     * Opens the exact domain editor’s read-only deletion preview.
     *
     * @param fx JavaFX test thread adapter
     * @param stage live workbench
     * @param dns exact fixture domain name
     * @return the separate deletion window
     * @throws Exception if the preview cannot open
     */
    private static Stage preview(FxFixture fx, Stage stage, String dns) throws Exception {
        fx.run(
                () -> {
                    for (Node n : stage.getScene().getRoot().lookupAll("#directoryTitle")) {
                        if (n instanceof Label label && dns.equals(label.getText())) {
                            ((Button) label.getParent().lookup("#directoryDeletion")).fire();
                            return;
                        }
                    }
                    throw new AssertionError("Missing domain detail " + dns);
                });
        fx.await("deletion window", () -> opened(dns) != null);
        return fx.call(() -> opened(dns));
    }

    /**
     * Finds the preview belonging to the selected fixture domain.
     *
     * @param domain expected DNS name
     * @return matching stage or null
     */
    private static Stage opened(String domain) {
        return Window.getWindows().stream()
                .filter(
                        w ->
                                w instanceof Stage s
                                        && s.getScene() != null
                                        && s.getTitle() != null
                                        && s.getTitle().contains(domain)
                                        && s.getScene().lookup("#deletionRows") != null)
                .map(Stage.class::cast)
                .findFirst()
                .orElse(null);
    }

    /**
     * Finds the deletion grid on the named window.
     *
     * @param stage deletion preview
     * @return visible row controls
     */
    @SuppressWarnings("unchecked")
    private static ListView<DomainDeletion.Row> rows(Stage stage) {
        return (ListView<DomainDeletion.Row>) stage.getScene().lookup("#deletionRows");
    }

    /**
     * Finds an actionable control by its accessibility ID.
     *
     * @param s workbench or deletion stage
     * @param id control ID
     * @return button from this stage
     */
    private static Button button(Stage s, String id) {
        return (Button) s.getScene().lookup("#" + id);
    }

    /**
     * Reads localized status from this stage.
     *
     * @param s workbench or deletion stage
     * @param id label ID
     * @return visible label text
     */
    private static String label(Stage s, String id) {
        return ((Label) s.getScene().lookup("#" + id)).getText();
    }

    /**
     * Waits for longer Stalwart scans without blocking the JavaFX application thread.
     *
     * @param fx JavaFX test thread adapter
     * @param what diagnostic description of the expected transition
     * @param ready condition evaluated on the JavaFX thread
     * @throws Exception if the condition cannot be evaluated
     */
    private static void await(FxFixture fx, String what, BooleanSupplier ready) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(70).toNanos();
        while (System.nanoTime() < deadline) {
            if (fx.call(ready::getAsBoolean)) return;
            Thread.sleep(80);
        }
        fail(what);
    }

    /**
     * Describes a failed pass using visible statuses and effect kinds.
     *
     * @param fx JavaFX test thread adapter
     * @param stage deletion preview
     * @return operator-visible outcome without transport payloads
     */
    private static String diagnostic(FxFixture fx, Stage stage) {
        try {
            return fx.call(
                    () ->
                            label(stage, "deletionReport")
                                    + " "
                                    + rows(stage).getItems().stream()
                                            .map(r -> r.step().effect() + "/" + r.status())
                                            .toList());
        } catch (Exception failure) {
            return "unavailable";
        }
    }
}
