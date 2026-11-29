package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;

import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.*;
import de.neitzel.net.jmap.core.*;
import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.*;

import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.stage.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.xbill.DNS.*;
import org.xbill.DNS.Record;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Real opt-in JavaFX operator workflow against a private Stalwart server and loopback DNS resolver.
 */
@FxTest
@ExtendWith(FixtureTrust.class)
@EnabledIfEnvironmentVariable(named = "STALWART_FX_FIXTURE", matches = ".+")
@EnabledIfEnvironmentVariable(named = "STALWART_DOMAIN_SETUP_WRITE", matches = "1")
class ControlledDomainSetupIT {
    /** Creates the fixture for one domain setup test. */
    ControlledDomainSetupIT() {}

    /**
     * Creates a disposable domain, observes failing DNS checks, corrects the answers and reruns the
     * selected step.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param tmp isolated directory for the domain setup test
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void createsDomainMeasuresWrongThenCorrectedRecordsAndReturnsToSelectedStep(
            FxFixture fx, @TempDir Path tmp) throws Exception {
        var fixture = Path.of(System.getenv("STALWART_FX_FIXTURE"));
        var config =
                JsonParser.parseString(Files.readString(fixture.resolve("profile.json")))
                        .getAsJsonObject();
        var key =
                JsonParser.parseString(Files.readString(fixture.resolve("domain-setup-key.json")))
                        .getAsJsonObject();
        var origin = URI.create(config.get("base_url").getAsString());
        assertEquals("127.0.0.1", origin.getHost());
        assertEquals("https", origin.getScheme());
        assertEquals("fx.test", config.get("domain").getAsString());
        var name = "check29-" + UUID.randomUUID().toString().substring(0, 12) + ".fx.test";
        new ServerProfiles(tmp)
                .save(
                        new ServerProfile(
                                UUID.randomUUID(),
                                "Domain setup fixture",
                                "local",
                                origin,
                                ServerProfile.Method.API_KEY,
                                ""));
        var stage = fx.call(Stage::new);
        var app =
                fx.call(
                        () -> {
                            var w = new Workspace(stage, new WorkspaceFiles(tmp), Locale.ENGLISH);
                            stage.show();
                            ((PasswordField) stage.getScene().lookup("#profileKey"))
                                    .setText(key.get("token").getAsString());
                            click(stage.getScene().getRoot(), "profileConnect");
                            return w;
                        });
        String id = null;
        Map<String, KeyIdentity> ownedKeys = Map.of();
        try (var dns = new TestDns()) {
            fx.await("limited user connected", () -> app.sessions().current() != null);
            assertFalse(app.sessions().current().allows("sysTaskGet"));
            fx.run(() -> click(stage.getScene().getRoot(), "openDirectory"));
            fx.await(
                    "domain collection",
                    () ->
                            stage.getScene().lookup("#directoryProgress") instanceof Label l
                                    && l.getText().contains("Loaded"));
            fx.run(() -> click(stage.getScene().getRoot(), "directoryCreate"));
            var create = fx.call(() -> window("editStage"));
            fx.run(
                    () -> {
                        ((TextField) create.lookup("#editValue")).setText(name);
                        click(create, "editStage");
                        click(create, "editApply");
                    });
            fx.await(
                    "domain independently confirmed",
                    () -> create.lookup("#editSetup").isVisible());
            id =
                    fx.call(
                            () ->
                                    ((DirectoryPlan.Line)
                                                    ((ListView<?>) create.lookup("#editPreview"))
                                                            .getItems()
                                                            .getFirst())
                                            .resultId());
            final String domainId = id;
            ownedKeys = captureKeys(app.sessions().current(), id);
            fx.run(() -> click(create, "editSetup"));
            var setup = fx.call(() -> window("setupSteps"));
            fx.await(
                    "generated server zone",
                    () -> items(setup).stream().anyMatch(r -> r.key().equals(name + ". MX")));
            var end = Instant.now().plusSeconds(90);
            while (!fx.call(
                            () ->
                                    items(setup).stream()
                                                    .anyMatch(r -> r.key().contains("._domainkey."))
                                            && ((TextArea) setup.lookup("#setupRegistry"))
                                                    .getText()
                                                    .contains("active"))
                    && Instant.now().isBefore(end)) {
                Thread.sleep(1000);
                fx.run(() -> click(setup, "setupLoad"));
            }
            fx.await(
                    "active DKIM and unavailable ACME",
                    () -> {
                        String s = ((TextArea) setup.lookup("#setupRegistry")).getText();
                        return s.contains("active") && s.contains("ACME · Permission missing");
                    });
            fx.run(
                    () -> {
                        field(setup, "setupResolver", "127.0.0.1");
                        field(setup, "setupDnsPort", Integer.toString(dns.socket.getLocalPort()));
                        field(setup, "setupTlsHost", "localhost");
                        field(setup, "setupTlsPort", Integer.toString(origin.getPort()));
                        field(setup, "setupTlsAddress", "127.0.0.1");
                        field(setup, "setupDays", "120");
                    });
            var mx =
                    fx.call(
                            () ->
                                    items(setup).stream()
                                            .filter(r -> r.key().equals(name + ". MX"))
                                            .findFirst()
                                            .orElseThrow());
            var dkim =
                    fx.call(
                            () ->
                                    items(setup).stream()
                                            .filter(r -> r.key().contains("._domainkey."))
                                            .findFirst()
                                            .orElseThrow());
            for (var record : List.of(mx, dkim)) {
                perform(fx, setup, record.key(), "setup.DIFFERENT");
                dns.answers.put(record.key(), record.records().expected());
                var good = perform(fx, setup, record.key(), "setup.MATCH");
                assertTrue(good.source().contains("127.0.0.1"));
                assertNotNull(good.time());
            }
            var tls = perform(fx, setup, "TLS", "setup.WARNING");
            assertTrue(tls.actual().contains("PKIX"));
            assertTrue(tls.actual().matches(".*SHA-256 [0-9a-f]{64}.*"));
            fx.run(() -> click(setup, "setupBack"));
            var editorId =
                    new DockableId(
                            DirectoryLocation.object(app.sessions().current(), "d:" + domainId));
            fx.await(
                    "confirmed domain dockable",
                    () -> app.docking().findDockable(editorId).isPresent());
            var detail =
                    fx.call(
                            () ->
                                    (Parent)
                                            app.docking()
                                                    .findDockable(editorId)
                                                    .orElseThrow()
                                                    .getContent());
            fx.run(() -> click(detail, "directorySetup"));
            assertSame(setup, fx.call(() -> window("setupSteps")));
            assertEquals(
                    "TLS",
                    fx.call(
                            () ->
                                    ((DomainSetupWindow.Row)
                                                    ((ListView<?>) setup.lookup("#setupSteps"))
                                                            .getSelectionModel()
                                                            .getSelectedItem())
                                            .key()));
        } finally {
            try {
                if (id != null) cleanup(app.sessions().current(), id, name, ownedKeys);
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Public stable identifiers of one auto-provisioned fixture key.
     *
     * @param id registry ID of the signing key
     * @param domain owning domain ID
     * @param type signing algorithm reported by the registry
     * @param selector DNS selector belonging to the key
     */
    record KeyIdentity(String id, String domain, String type, String selector) {}

    /**
     * Reads the exact public identities currently bound to a disposable domain.
     *
     * @param dir authenticated directory reader for the fixture server
     * @param id registry ID of the disposable domain
     * @param selected key IDs to read directly, or null to query keys belonging to the domain
     * @return observed identities indexed by registry key ID
     */
    private static Map<String, KeyIdentity> keys(
            StalwartDirectory dir, String id, List<String> selected) {
        if (selected == null) {
            var scan =
                    dir.dkimSignatures()
                            .query(new JmapQuery(64).filter(Map.of("domainId", id)))
                            .result()
                            .toCompletableFuture()
                            .join();
            assertEquals(JmapReadResult.Status.COMPLETE, scan.status());
            selected = scan.ids();
        }
        var rows = dir.dkimSignatures().get(selected).result().toCompletableFuture().join();
        assertEquals(JmapReadResult.Status.COMPLETE, rows.status());
        var result = new LinkedHashMap<String, KeyIdentity>();
        for (var key : rows.objects().values()) {
            assertEquals(id, key.domain().id());
            assertNotNull(key.selector());
            assertFalse(key.selector().isBlank());
            result.put(key.id(), new KeyIdentity(key.id(), id, key.algorithm(), key.selector()));
        }
        return Map.copyOf(result);
    }

    /**
     * Captures only the expected RSA and Ed25519 keys created with this fixture domain.
     *
     * @param owner authenticated session owning the disposable domain
     * @param id registry ID of that domain
     * @return recorded identities of both automatically provisioned signing keys
     * @throws Exception if a fixture read or polling delay cannot complete
     */
    private static Map<String, KeyIdentity> captureKeys(ProfileSessions.Context owner, String id)
            throws Exception {
        var dir =
                new StalwartDirectory(
                        owner.client(), owner.session(), owner.accountId(), owner.schema());
        var types = Set.of("Dkim1RsaSha256", "Dkim1Ed25519Sha256");
        var deadline = Instant.now().plusSeconds(60);
        do {
            var snapshot = keys(dir, id, null);
            var found = new HashSet<String>();
            for (var key : snapshot.values()) {
                assertTrue(types.contains(key.type()));
                assertTrue(found.add(key.type()));
            }
            if (found.equals(types)) return snapshot;
            Thread.sleep(400);
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("Automatic signing key identities could not be established");
    }

    /**
     * Refuses cleanup of any new, changed or cross-domain key before the first deletion.
     *
     * @param owned identities captured when the fixture domain was created
     * @param scoped keys currently returned by the domain-scoped query
     * @param direct keys currently returned by direct reads of the recorded IDs
     * @return IDs present in both current reads and matching the recorded identities
     */
    static List<String> removable(
            Map<String, KeyIdentity> owned,
            Map<String, KeyIdentity> scoped,
            Map<String, KeyIdentity> direct) {
        assertEquals(2, owned.size(), "Automatic key pair was not observed at creation");
        assertEquals(scoped, direct, "Domain query and direct read disagree");
        for (var entry : scoped.entrySet())
            assertEquals(owned.get(entry.getKey()), entry.getValue(), "Unrecognized signing key");
        return List.copyOf(scoped.keySet());
    }

    /**
     * Removes recorded signing keys and the disposable domain after reconfirming their identities.
     *
     * @param owner authenticated fixture session that owns the disposable domain
     * @param id registry ID of the disposable domain
     * @param name expected domain name recorded at creation
     * @param ownedKeys signing key identities recorded immediately after domain creation
     */
    private static void cleanup(
            ProfileSessions.Context owner,
            String id,
            String name,
            Map<String, KeyIdentity> ownedKeys) {
        var dir =
                new StalwartDirectory(
                        owner.client(), owner.session(), owner.accountId(), owner.schema());
        var observed =
                dir.domains()
                        .get(List.of(id))
                        .result()
                        .toCompletableFuture()
                        .join()
                        .objects()
                        .get(id);
        assertNotNull(observed);
        assertEquals(name, observed.name());
        var writer =
                new RegistryWriter(
                        owner.client(),
                        owner.session(),
                        owner.accountId(),
                        owner.scopes(),
                        owner.info(),
                        owner.schema());
        var known =
                removable(
                        ownedKeys,
                        keys(dir, id, null),
                        keys(dir, id, List.copyOf(ownedKeys.keySet())));
        for (String key : known)
            assertEquals(
                    RegistryWriteResult.Status.APPLIED,
                    writer.destroy(RegistryWriter.Kind.DKIM, key).join().status());
        assertTrue(keys(dir,id,null).isEmpty(),"Domain gained or retained a signing key before deletion");
        assertTrue(keys(dir,id,List.copyOf(ownedKeys.keySet())).isEmpty(),"A recorded signing key still exists");
        assertEquals(
                RegistryWriteResult.Status.APPLIED,
                writer.destroy(RegistryWriter.Kind.DOMAIN, id).join().status());
    }

    /**
     * Fires a setup action by its CSS ID.
     *
     * @param root root of the fixture view containing the control
     * @param id CSS ID of the requested control
     */
    private static void click(Parent root, String id) {
        ((Button) root.lookup("#" + id)).fire();
    }

    /**
     * Fills a named text input in the setup dialog.
     *
     * @param root root of the fixture view containing the control
     * @param id CSS ID of the requested control
     * @param value value to display in the field
     */
    private static void field(Parent root, String id, String value) {
        ((TextField) root.lookup("#" + id)).setText(value);
    }

    /**
     * Locates a visible window by a control in its content.
     *
     * @param id CSS ID of the requested control
     * @return root containing the requested control
     */
    private static Parent window(String id) {
        return Window.getWindows().stream()
                .filter(Window::isShowing)
                .map(w -> w.getScene().getRoot())
                .filter(p -> p.lookup("#" + id) != null)
                .findFirst()
                .orElseThrow();
    }

    /**
     * Reads the step list displayed in the setup window.
     *
     * @param p root of the domain setup dialog
     * @return visible setup steps in display order
     */
    @SuppressWarnings("unchecked")
    private static List<DomainSetupWindow.Row> items(Parent p) {
        return ((ListView<DomainSetupWindow.Row>) p.lookup("#setupSteps")).getItems();
    }

    /**
     * Runs one setup check and waits for the expected outcome.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param p root of the domain setup dialog
     * @param key identifier of the setup step to run
     * @param expected expected setup-row outcome after completion
     * @return updated row for that check
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @SuppressWarnings("unchecked")
    private static DomainSetupWindow.Row perform(
            FxFixture fx, Parent p, String key, String expected) throws Exception {
        fx.run(
                () -> {
                    var list = (ListView<DomainSetupWindow.Row>) p.lookup("#setupSteps");
                    list.getSelectionModel()
                            .select(
                                    items(p).stream()
                                            .filter(r -> r.key().equals(key))
                                            .findFirst()
                                            .orElseThrow());
                    click(p, "setupRunOne");
                });
        fx.await(
                key + " " + expected,
                () ->
                        items(p).stream()
                                .anyMatch(
                                        s -> s.key().equals(key) && s.outcome().equals(expected)));
        return fx.call(
                () -> items(p).stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow());
    }

    /** Loopback DNS responder whose MX and TXT answers can be changed between setup checks. */
    private static final class TestDns implements AutoCloseable {
        /** UDP listener serving the fixture zone. */
        final DatagramSocket socket;
        /** DNS records indexed by fully qualified name and record type. */
        final Map<String, List<String>> answers = new ConcurrentHashMap<>();

        /**
         * Starts the UDP listener and dispatches fixture answers on a virtual thread.
         *
         * @throws IOException if the loopback listener cannot bind
         */
        TestDns() throws IOException {
            socket = new DatagramSocket(0, InetAddress.ofLiteral("127.0.0.1"));
            Thread.startVirtualThread(
                    () -> {
                        while (!socket.isClosed())
                            try {
                                var packet = new DatagramPacket(new byte[4096], 4096);
                                socket.receive(packet);
                                var query =
                                        new Message(
                                                Arrays.copyOf(
                                                        packet.getData(), packet.getLength()));
                                var q = query.getQuestion();
                                var answer = new Message(query.getHeader().getID());
                                answer.getHeader().setFlag(Flags.QR);
                                answer.addRecord(q, Section.QUESTION);
                                var values =
                                        answers.getOrDefault(
                                                q.getName() + " " + Type.string(q.getType()),
                                                q.getType() == Type.MX
                                                        ? List.of("99 wrong.fx.test.")
                                                        : List.of("\"incorrect\""));
                                for (var value : values)
                                    answer.addRecord(
                                            Record.fromString(
                                                    q.getName(),
                                                    q.getType(),
                                                    DClass.IN,
                                                    60,
                                                    value,
                                                    Name.root),
                                            Section.ANSWER);
                                var out = answer.toWire();
                                socket.send(
                                        new DatagramPacket(
                                                out, out.length, packet.getSocketAddress()));
                            } catch (IOException closed) {
                                if (!socket.isClosed()) throw new UncheckedIOException(closed);
                            }
                    });
        }

        /** Closes the UDP socket so the responder exits. */
        @Override
        public void close() {
            socket.close();
        }
    }
}
