package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.core.JmapReadResult;
import de.neitzel.net.jmap.stalwart.directory.*;
import de.neitzel.net.jmap.stalwart.management.Task;
import de.neitzel.stalwartadminfx.checks.protocol.*;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;

import org.xbill.DNS.ResolverConfig;
import org.xbill.DNS.Type;

import java.net.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Callable;

/**
 * One profile-bound domain setup window retaining its selected DNS or certificate step for return
 * navigation.
 */
final class DomainSetupWindow {
    /**
     * Public evidence for one selectable step.
     *
     * @param key stable record owner and type, or TLS endpoint step
     * @param expected publication proposal or certificate reference
     * @param actual actual measurement evidence
     * @param source measurement location and endpoint
     * @param outcome translation key for the classified result
     * @param time measurement completion time, null before first run
     * @param records DNS comparison, null for the TLS step
     */
    record Row(
            String key,
            String expected,
            String actual,
            String source,
            String outcome,
            Instant time,
            DomainZoneAudit.Records records) {}

    /**
     * Read-only endpoint controls captured together on the FX thread.
     *
     * @param dns resolver or null when DNS configuration was invalid
     * @param host TLS reference identity
     * @param port selected implicit TLS port
     * @param address optional override of the TLS connection address
     * @param warningDays certificate warning threshold
     */
    record Inputs(InetSocketAddress dns, String host, int port, String address, int warningDays) {}

    /** Supplies current directory state and localized setup actions. */
    private final DirectoryWorkspace model;
    /** Provides authenticated registry access for this setup window. */
    private final ProfileSessions sessions;
    /** Session identity that supplied the selected domain. */
    private final ProfileSessions.Context owner;
    /** Stable registry ID of the domain under inspection. */
    private final String id;
    /** Domain name used in proposed records and network checks. */
    private final String name;
    /** Restores navigation to the originating directory view. */
    private final Runnable back;
    /** Window hosting the setup records and check controls. */
    private final Stage stage = new Stage();
    /** Lists proposed DNS records with their observed evidence. */
    private final ListView<Row> rows = new ListView<>();
    /** Shows the selected record's proposed and observed values. */
    private final TextArea detail = new TextArea();
    /** Shows registry metadata associated with the selected domain. */
    private final TextArea metadata = new TextArea();
    /** Accepts an optional DNS resolver override. */
    private final TextField resolver = new TextField();
    /** Accepts the port used for that DNS resolver. */
    private final TextField dnsPort = new TextField();
    /** Accepts the TLS listener hostname used for certificate verification. */
    private final TextField tlsHost = new TextField();
    /** Accepts the target port for the TLS check. */
    private final TextField tlsPort = new TextField("465");
    /** Accepts an optional listener address override. */
    private final TextField tlsAddress = new TextField();
    /** Accepts the certificate-expiry warning threshold in days. */
    private final TextField days = new TextField("30");
    /** Runs the checks for the displayed setup. */
    private final Button run = new Button();
    /** Runs the check for a single selected record. */
    private final Button one = new Button();
    /** Reloads the proposed settings from the registry. */
    private final Button reload = new Button();
    /** Displays the latest progress or setup outcome. */
    private final Label status = new Label();
    /** Refreshes the metadata display after directory changes. */
    private final InvalidationListener registryChanged = ignored -> metadata();
    /** Interruptible background thread carrying out the active check. */
    private volatile Thread worker;
    /** Revision used to suppress results from a superseded check. */
    private long generation;
    /** Whether the registry proposal has been loaded. */
    private boolean loaded;
    /** Translation key describing the latest proposal state. */
    private String proposalState = "setup.notRun";

    /**
     * Binds the window to the verified domain and its owner session.
     *
     * @param model directory metadata and display translations
     * @param sessions owning session service
     * @param owner identity that supplied the domain
     * @param id confirmed registry ID
     * @param name primary DNS name of the domain
     * @param parent workbench window
     * @param back displays this domain's dockable
     */
    DomainSetupWindow(
            DirectoryWorkspace model,
            ProfileSessions sessions,
            ProfileSessions.Context owner,
            String id,
            String name,
            Window parent,
            Runnable back) {
        this.model = model;
        this.sessions = sessions;
        this.owner = owner;
        this.id = id;
        this.name = name;
        this.back = back;
        stage.initOwner(parent);
        stage.setTitle(t("setup.title") + " · " + name);
        rows.setId("setupSteps");
        detail.setId("setupEvidence");
        metadata.setId("setupRegistry");
        status.setId("setupStatus");
        detail.setEditable(false);
        detail.setWrapText(true);
        detail.setPrefRowCount(5);
        metadata.setEditable(false);
        metadata.setWrapText(true);
        metadata.setPrefRowCount(4);
        var server = ResolverConfig.getCurrentConfig().server();
        if (server != null && server.getAddress() != null)
            resolver.setText(server.getAddress().getHostAddress());
        dnsPort.setText(server == null ? "53" : Integer.toString(server.getPort()));
        tlsHost.setText(name);
        var inputs = new GridPane();
        inputs.setHgap(6);
        inputs.setVgap(5);
        input(inputs, 0, 0, "setup.resolver", resolver, "setupResolver");
        input(inputs, 0, 1, "setup.port", dnsPort, "setupDnsPort");
        input(inputs, 1, 0, "setup.tlsHost", tlsHost, "setupTlsHost");
        input(inputs, 1, 1, "setup.port", tlsPort, "setupTlsPort");
        input(inputs, 2, 0, "setup.tlsAddress", tlsAddress, "setupTlsAddress");
        input(inputs, 2, 1, "setup.days", days, "setupDays");
        rows.setCellFactory(
                v ->
                        new ListCell<>() {
                            /** {@inheritDoc} */
                            @Override
                            protected void updateItem(Row r, boolean empty) {
                                super.updateItem(r, empty);
                                setText(
                                        empty || r == null
                                                ? null
                                                : r.key() + " · " + t(r.outcome()));
                            }
                        });
        rows.getSelectionModel().selectedItemProperty().addListener((o, b, a) -> evidence());
        command(
                reload,
                "setupLoad",
                "setup.load",
                () -> {
                    model.refreshIfOpen();
                    load();
                });
        command(run, "setupRun", "setup.run", () -> measure(false));
        command(one, "setupRunOne", "setup.one", () -> measure(true));
        var domain = new Button();
        command(
                domain,
                "setupBack",
                "setup.back",
                () -> {
                    stage.hide();
                    back.run();
                });
        var root =
                new VBox(
                        7,
                        new Label(owner.profile().name() + " · " + name + " [" + id + "]"),
                        inputs,
                        new FlowPane(6, 4, reload, run, one, domain),
                        status,
                        rows,
                        detail,
                        new Label(t("setup.registry")),
                        metadata);
        root.setPadding(new Insets(10));
        VBox.setVgrow(rows, Priority.ALWAYS);
        stage.setScene(new Scene(root, 880, 690));
        stage.setOnHidden(
                e -> {
                    generation++;
                    if (worker != null) worker.interrupt();
                    worker = null;
                    buttons();
                });
        model.state.addListener(registryChanged);
    }

    /**
     * Checks whether a cached window still represents this verified primary name.
     *
     * @param currentName current name of the same registry identity
     * @return true for the same DNS name
     */
    boolean represents(String currentName) {
        return name.equalsIgnoreCase(currentName);
    }

    /** Opens the same window at its last selected setup step. */
    void show() {
        stage.show();
        stage.toFront();
        metadata();
        if (!loaded) load();
        else evidence();
    }

    /** Closes the session-owned window and releases the registry subscription. */
    void close() {
        model.state.removeListener(registryChanged);
        stage.close();
    }

    /**
     * Resolves localized presentation text.
     *
     * @param key bundle key
     * @return localized text
     */
    private String t(String key) {
        return model.text(key);
    }

    /**
     * Associates a visible label with an editable probe parameter.
     *
     * @param grid parameter grid
     * @param row grid row
     * @param pair column pair
     * @param key label translation
     * @param field input control
     * @param controlId accessibility identifier
     */
    private void input(
            GridPane grid, int row, int pair, String key, TextField field, String controlId) {
        var label = new Label(t(key));
        label.setLabelFor(field);
        field.setId(controlId);
        grid.add(label, pair * 2, row);
        grid.add(field, pair * 2 + 1, row);
    }

    /**
     * Binds an operator action.
     *
     * @param button command
     * @param controlId UI identifier
     * @param key translation key
     * @param action requested work
     */
    private void command(Button button, String controlId, String key, Runnable action) {
        button.setId(controlId);
        button.setText(t(key));
        button.setOnAction(e -> action.run());
    }

    /**
     * Reads the generated zone for this single domain and preserves selection by record owner and
     * type.
     */
    private void load() {
        if (owner != sessions.current()) return;
        var initial = rows.getSelectionModel().getSelectedItem();
        String keep = initial == null ? null : initial.key();
        background(
                () -> readZone(sessions, owner, id, name),
                (records, failed) -> {
                    loaded = true;
                    proposalState =
                            failed
                                    ? "setup.noZone"
                                    : records.isEmpty() ? "setup.empty" : "setup.ready";
                    var list = new ArrayList<Row>();
                    if (!failed)
                        for (var group : records)
                            list.add(
                                    new Row(
                                            group.owner() + " " + Type.string(group.type()),
                                            String.join("\n", group.expected()),
                                            "",
                                            "",
                                            "setup.notRun",
                                            null,
                                            group));
                    if (!failed && tlsHost.getText().equals(name)) {
                        records.stream()
                                .filter(
                                        r ->
                                                r.type() == Type.MX
                                                        && r.owner()
                                                                .toString()
                                                                .equalsIgnoreCase(name + "."))
                                .flatMap(r -> r.expected().stream())
                                .findFirst()
                                .ifPresent(
                                        mx -> {
                                            var parts = mx.split("\\s+");
                                            if (parts.length == 2 && !parts[1].equals("."))
                                                tlsHost.setText(parts[1].replaceFirst("\\.$", ""));
                                        });
                    }
                    list.add(
                            new Row(
                                    "TLS",
                                    t("setup.certReference"),
                                    "",
                                    "",
                                    "setup.notRun",
                                    null,
                                    null));
                    rows.getItems().setAll(list);
                    var choice =
                            list.stream()
                                    .filter(r -> r.key().equals(keep))
                                    .findFirst()
                                    .orElse(list.getFirst());
                    rows.getSelectionModel().select(choice);
                    status.setText(t(proposalState));
                    evidence();
                });
    }

    /**
     * Reads one verified registry proposal while retaining transport cancellation ownership.
     *
     * @param sessions active profile service
     * @param owner identity that opened the setup window
     * @param id confirmed registry ID
     * @param name confirmed primary DNS name
     * @return server publication proposals
     * @throws Exception when interrupted, unauthorized or unable to parse a complete proposal
     */
    static List<DomainZoneAudit.Records> readZone(
            ProfileSessions sessions, ProfileSessions.Context owner, String id, String name)
            throws Exception {
        var actual = new java.util.concurrent.atomic.AtomicReference<DirectoryRead<DomainZone>>();
        var pending =
                sessions.read(
                        owner,
                        c -> {
                            var directory =
                                    new StalwartDirectory(
                                            c.client(), c.session(), c.accountId(), c.schema());
                            var call = directory.domainZone(id);
                            actual.set(call);
                            return call.result().toCompletableFuture();
                        });
        DirectoryResult<DomainZone> result;
        try {
            result = pending.get();
        } catch (InterruptedException stopped) {
            var call = actual.get();
            if (call != null) call.cancel();
            throw stopped;
        }
        if (result.status() != JmapReadResult.Status.COMPLETE || !result.notFound().isEmpty())
            throw new IllegalStateException();
        var zone = result.objects().get(id);
        if (zone == null || !name.equalsIgnoreCase(zone.name()) || zone.zoneFile() == null)
            throw new IllegalStateException();
        return DomainZoneAudit.parse(name, zone.zoneFile());
    }

    /**
     * Captures inputs once for this run and updates only the selected step when requested.
     *
     * @param selectedOnly true to repeat the open step
     */
    private void measure(boolean selectedOnly) {
        var selected = rows.getSelectionModel().getSelectedItem();
        if (selectedOnly && selected == null) return;
        var targets = selectedOnly ? List.of(selected) : List.copyOf(rows.getItems());
        InetSocketAddress endpoint = null;
        try {
            endpoint =
                    new InetSocketAddress(
                            InetAddress.ofLiteral(resolver.getText().strip()),
                            Integer.parseInt(dnsPort.getText()));
        } catch (IllegalArgumentException invalid) {
            /* DNS steps display unavailable. */
        }
        var inputs =
                new Inputs(
                        endpoint,
                        tlsHost.getText().strip(),
                        number(tlsPort),
                        tlsAddress.getText().strip(),
                        number(days));
        background(
                () -> {
                    var next = new LinkedHashMap<String, Row>();
                    for (var target : targets) {
                        if (worker != Thread.currentThread()
                                || Thread.interrupted()
                                || sessions.current() != owner) throw new InterruptedException();
                        next.put(target.key(), probe(target, inputs));
                    }
                    return next;
                },
                (next, failed) -> {
                    if (failed) {
                        status.setText(t("setup.unavailable"));
                        return;
                    }
                    var list =
                            rows.getItems().stream()
                                    .map(r -> next.getOrDefault(r.key(), r))
                                    .toList();
                    rows.getItems().setAll(list);
                    if (selected != null)
                        rows.getSelectionModel()
                                .select(next.getOrDefault(selected.key(), selected));
                    status.setText(t(proposalState));
                    evidence();
                });
    }

    /**
     * Parses an operator-supplied number without affecting other measurements.
     *
     * @param input field containing a decimal integer
     * @return the value, or -1 for invalid input
     */
    private static int number(TextField input) {
        try {
            return Integer.parseInt(input.getText().strip());
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    /**
     * Runs the shared TLS adapter or compares the published DNS RRset from this desktop.
     *
     * @param row original server expectation
     * @param inputs explicit measurement locations
     * @return independent evidence for this step
     */
    static Row probe(Row row, Inputs inputs) {
        boolean dns = row.records() != null;
        String source =
                dns
                        ? Objects.toString(inputs.dns(), "—")
                        : inputs.host()
                                + ":"
                                + inputs.port()
                                + (inputs.address().isEmpty() ? "" : " [" + inputs.address() + "]");
        String expected =
                dns ? row.expected() : inputs.host() + " · " + inputs.warningDays() + " d";
        try {
            if (dns) {
                if (inputs.dns() == null) throw new IllegalArgumentException();
                var result = row.records().lookup(inputs.dns());
                return new Row(
                        row.key(),
                        expected,
                        String.join("\n", result.actual()),
                        source,
                        "setup." + result.state(),
                        Instant.now(),
                        row.records());
            }
            var target =
                    new ProtocolTarget(
                            UUID.randomUUID(),
                            "TLS",
                            "tls",
                            ProtocolTarget.Method.TLS,
                            inputs.host(),
                            inputs.port(),
                            inputs.address().isEmpty() ? null : inputs.address(),
                            null,
                            null,
                            5,
                            inputs.warningDays());
            var result = ProtocolChecks.certificate(target, Instant.now().plusSeconds(5));
            return new Row(
                    row.key(),
                    expected,
                    result.evidence(),
                    source,
                    "setup." + result.finding(),
                    Instant.now(),
                    null);
        } catch (Exception failure) {
            return new Row(
                    row.key(),
                    expected,
                    "",
                    source,
                    "setup.UNAVAILABLE",
                    Instant.now(),
                    row.records());
        }
    }

    /**
     * Starts one bounded worker and publishes its result only to the originating live window.
     *
     * @param work protocol or registry operation
     * @param render FX-thread result callback with failure indicator
     * @param <T> result type
     */
    private <T> void background(
            Callable<T> work, java.util.function.BiConsumer<T, Boolean> render) {
        if (worker != null || sessions.current() != owner) return;
        long ticket = ++generation;
        status.setText(t("setup.running"));
        worker =
                Thread.ofVirtual()
                        .unstarted(
                                () -> {
                                    T value = null;
                                    boolean error = false;
                                    try {
                                        value = work.call();
                                    } catch (Exception failed) {
                                        error = true;
                                    }
                                    T result = value;
                                    boolean failed = error;
                                    Platform.runLater(
                                            () -> {
                                                if (ticket != generation
                                                        || owner != sessions.current()
                                                        || !stage.isShowing()) return;
                                                worker = null;
                                                render.accept(result, failed);
                                                buttons();
                                            });
                                });
        worker.start();
        buttons();
    }

    /** Updates action availability according to current evidence and in-flight work. */
    private void buttons() {
        reload.setDisable(worker != null);
        run.setDisable(worker != null || !loaded);
        one.setDisable(worker != null || rows.getSelectionModel().getSelectedItem() == null);
    }

    /**
     * Shows exact expected and measured values, observation time and source for the selected row.
     */
    private void evidence() {
        var r = rows.getSelectionModel().getSelectedItem();
        detail.setText(
                r == null
                        ? ""
                        : t("setup.expected")
                                + "\n"
                                + r.expected()
                                + "\n"
                                + t("setup.actual")
                                + "\n"
                                + (r.actual().isEmpty() ? t(r.outcome()) : r.actual())
                                + "\n"
                                + t("setup.desktop")
                                + " · "
                                + r.source()
                                + " · "
                                + Objects.toString(r.time(), "—"));
        buttons();
    }

    /**
     * Renders the current signing phases and domain-specific ACME jobs with their registry source
     * status.
     */
    private void metadata() {
        var state = model.state.get();
        if (state == null) {
            metadata.clear();
            return;
        }
        var list = new ArrayList<String>();
        for (String section : List.of("DKIM", "TASK")) {
            boolean key = section.equals("DKIM");
            String label = key ? "DKIM" : "ACME";
            int count = 0;
            for (var row : state.index().rows()) {
                if (key
                        && row.record() instanceof DkimSignature sig
                        && sig.domain() != null
                        && id.equals(sig.domain().id())) {
                    list.add(
                            label
                                    + " · "
                                    + Objects.toString(sig.selector(), "—")
                                    + " · "
                                    + Objects.toString(sig.stage(), "—")
                                    + " · "
                                    + Objects.toString(sig.nextTransitionAt(), "—"));
                    count++;
                } else if (!key
                        && row.record() instanceof Task task
                        && "AcmeRenewal".equals(task.type())
                        && id.equals(task.domainId())) {
                    list.add(
                            label
                                    + " · "
                                    + task.id()
                                    + " · "
                                    + (task.status() == null ? "—" : task.status().type())
                                    + " · "
                                    + Objects.toString(task.due(), "—"));
                    count++;
                }
            }
            String issue = state.issues().get(section);
            if (issue != null) list.add(label + " · " + t(issue));
            else if (count == 0)
                list.add(
                        label
                                + " · "
                                + t(
                                        state.done() && !state.cancelled()
                                                ? "setup.empty"
                                                : "setup.pending"));
        }
        metadata.setText(
                owner.profile().name()
                        + " · Stalwart · "
                        + Objects.toString(state.observedAt(), "—")
                        + "\n"
                        + String.join("\n", list));
    }
}
