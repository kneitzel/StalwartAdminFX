package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.*;
import de.neitzel.stalwartadminfx.checks.*;
import de.neitzel.stalwartadminfx.checks.mail.*;

import jakarta.mail.*;

import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.*;
import java.util.*;

/**
 * Opens actual Operations targets on the private internal fixture and verifies each transport
 * combination.
 */
@EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
@ExtendWith(FixtureTrust.class)
@FxTest
class ControlledMailCheckIT {
    /** Creates the fixture for one mail route test. */
    ControlledMailCheckIT() {}

    /**
     * Verifies internal delivery between the fixture mailboxes through the configured mail transports.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param directory isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void internalTwoMailboxRouteAcrossAllTransports(FxFixture fx, @TempDir Path directory)
            throws Exception {
        Path fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var test =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var origin = URI.create(test.get("base_url").getAsString());
        assertEquals("127.0.0.1", origin.getHost());
        assertEquals("https", origin.getScheme());
        String source = test.get("sender").getAsString(),
                destination = test.get("receiver").getAsString();
        assertNotEquals(source, destination);
        assertTrue(source.endsWith("@" + test.get("domain").getAsString()));
        assertTrue(destination.endsWith("@" + test.get("domain").getAsString()));
        var targets = new ArrayList<MailTarget>();
        for (var sender : List.of(MailTarget.Method.JMAP, MailTarget.Method.SMTPS))
            for (var receiver : List.of(MailTarget.Method.JMAP, MailTarget.Method.IMAPS)) {
                var a =
                        new MailTarget.Endpoint(
                                sender,
                                origin.getHost(),
                                sender.smtp() ? test.get("smtp_port").getAsInt() : origin.getPort(),
                                source,
                                source,
                                "STALWART_PROBE_SENDER",
                                "",
                                "");
                var b =
                        new MailTarget.Endpoint(
                                receiver,
                                origin.getHost(),
                                receiver.imap()
                                        ? test.get("imap_port").getAsInt()
                                        : origin.getPort(),
                                destination,
                                destination,
                                "STALWART_PROBE_RECEIVER",
                                "",
                                "");
                targets.add(
                        new MailTarget(
                                UUID.randomUUID(),
                                sender + " / " + receiver,
                                "internal-" + targets.size(),
                                MailTarget.Route.INTERNAL,
                                a,
                                b,
                                null,
                                110,
                                35,
                                3,
                                true));
            }
        MailTargets.save(directory, targets);
        var stage = fx.call(Stage::new);
        var panel =
                fx.call(
                        () -> {
                            var ui =
                                    new Workspace(
                                            stage, new WorkspaceFiles(directory), Locale.ENGLISH);
                            stage.show();
                            return (Parent)
                                    ui.docking()
                                            .findDockable(new DockableId("operations"))
                                            .orElseThrow()
                                            .getContent();
                        });
        try {
            fx.await(
                    "mail routes loaded",
                    () ->
                            ((ComboBox<?>) panel.lookup("#check-profile")).getItems().size()
                                    == targets.size() + 1);
            for (int i = 0; i < targets.size(); i++) {
                int index = i + 1;
                var target = targets.get(i);
                fx.run(
                        () ->
                                ((ComboBox<?>) panel.lookup("#check-profile"))
                                        .getSelectionModel()
                                        .select(index));
                fx.await("mail target ready", () -> !panel.lookup("#start-check").isDisabled());
                fx.run(() -> ((Button) panel.lookup("#start-check")).fire());
                // Wire services may take longer than the standard FX fixture's UI-interaction
                // timeout.
                long end =
                        System.nanoTime()
                                + java.util.concurrent.TimeUnit.SECONDS.toNanos(
                                        target.timeoutSeconds() + 5L);
                String details = "";
                while (System.nanoTime() < end) {
                    details = fx.call(() -> ((Label) panel.lookup("#check-details")).getText());
                    if (details.contains("Exact Message-ID verified at destination")
                            && details.contains("Cleanup of confirmed JMAP objects")) break;
                    if (details.contains("Submission refused")
                            || details.contains("outcome unknown")
                            || details.contains("unavailable")
                            || details.contains("Recipient-specific delivery failure confirmed")
                            || details.contains("no verified receipt")) break;
                    Thread.sleep(100);
                }
                assertTrue(
                        details.contains("Exact Message-ID verified at destination"),
                        "Missing verified delivery for " + target.name() + ": " + details);
                assertTrue(details.contains("Submission accepted"));
                if (target.recipient().method().imap()) {
                    String marker =
                            details.lines()
                                    .filter(
                                            s ->
                                                    s.contains(
                                                            "Exact Message-ID verified at"
                                                                    + " destination"))
                                    .findFirst()
                                    .orElseThrow()
                                    .strip()
                                    .replace("Exact Message-ID verified at destination ", "");
                    // Inspect flags before any cleanup, using the fixture's explicit destination
                    // account.
                    var props = new Properties();
                    props.setProperty("mail.imap.ssl.enable", "true");
                    props.setProperty("mail.imap.ssl.checkserveridentity", "true");
                    props.setProperty("mail.imap.peek", "true");
                    try (var store = Session.getInstance(props).getStore("imap")) {
                        store.connect(
                                origin.getHost(),
                                target.recipient().port(),
                                destination,
                                System.getenv(target.recipient().credential()));
                        var box = store.getFolder("INBOX");
                        box.open(Folder.READ_ONLY);
                        try {
                            var found =
                                    Arrays.stream(
                                                    box.search(
                                                            new jakarta.mail.search.SubjectTerm(
                                                                    marker.substring(
                                                                            0,
                                                                            marker.indexOf('@')))))
                                            .filter(
                                                    msg -> {
                                                        try {
                                                            return Arrays.equals(
                                                                    msg.getHeader("Message-ID"),
                                                                    new String[] {
                                                                        "<" + marker + ">"
                                                                    });
                                                        } catch (Exception ex) {
                                                            throw new IllegalStateException(ex);
                                                        }
                                                    })
                                            .toList();
                            assertEquals(1, found.size());
                            assertFalse(found.getFirst().isSet(Flags.Flag.SEEN));
                        } finally {
                            box.close(false);
                        }
                    }
                }
            }
        } finally {
            fx.run(stage::hide);
        }
    }
}
