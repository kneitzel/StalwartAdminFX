package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.*;
import de.neitzel.fx.i18n.*;
import de.neitzel.fx.view.*;
import de.neitzel.net.jmap.core.*;
import de.neitzel.net.jmap.stalwart.management.*;
import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot.Source;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.*;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;

import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Lower dockable for passive, session-scoped Stalwart observations and queue correlations. */
final class TelemetryPanel implements AutoCloseable {
    private final ProfileSessions sessions;
    private final ObservableValue<ProfileSessions.Context> context;
    private final Localizer language;
    private final Messages messages;
    private final ProfileSessions.Browser browser;
    private final Consumer<String> open;
    private final ViewModelContext models = new ViewModelContext();
    private final LoadedView view;
    private final VBox root;
    private final TableView<TelemetryRows.Row> table;
    private final Label gap;
    private final ComboBox<Source> source = new ComboBox<>();
    private final ComboBox<Integer> minutes = new ComboBox<>();
    private final TextField node = new TextField();
    private final TextField queue = new TextField();
    private final PasswordField scrape = new PasswordField();
    private final Button refresh = new Button(),
            pause = new Button(),
            external = new Button(),
            showQueue = new Button();
    private final TelemetryRows rows = new TelemetryRows();
    private final InvalidationListener auth = ignored -> resetOwner();
    private final InvalidationListener locale = ignored -> translate();
    private CompletableFuture<TelemetrySnapshot> pending;
    private TelemetryInbox<TelemetrySnapshot> inbox;
    private long generation;
    private boolean closed;
    private boolean choosingQueue;
    private String state = "profile.locked";
    private Instant lastObserved, gapAt;
    private ProfileSessions.Context owner;
    private String appliedNode = "", appliedQueue = "";
    private Duration appliedWindow = Duration.ofHours(1);

    /**
     * Opens the managed telemetry view and observes the active profile for its lifetime.
     *
     * @param context observable authenticated context published on the FX thread
     * @param sessions owner of the JMAP client and dedicated Stalwart HTTP adapter
     * @param language current workbench locale
     * @param messages localized controls and source status
     * @param dependencies managed NeitzelLib view bindings
     * @param browser OS launcher for a user-selected external dashboard
     * @param open queue editor navigation on the FX thread
     */
    @SuppressWarnings("unchecked")
    TelemetryPanel(
            ObservableValue<ProfileSessions.Context> context,
            ProfileSessions sessions,
            Localizer language,
            Messages messages,
            ViewDependencies dependencies,
            ProfileSessions.Browser browser,
            Consumer<String> open) {
        this.context = context;
        this.sessions = sessions;
        this.language = language;
        this.messages = messages;
        this.browser = browser;
        this.open = open;
        view =
                ViewLoader.loadWithDependencies(
                        TelemetryPanel.class.getResource("Telemetry.fxml"),
                        new TelemetryDocument(),
                        dependencies,
                        models);
        root = (VBox) view.getRoot();
        root.setPadding(new Insets(7));
        root.setUserData(this);
        var tools = (FlowPane) root.lookup("#telemetryTools");
        table = (TableView<TelemetryRows.Row>) root.lookup("#telemetryRows");
        gap = (Label) root.lookup("#telemetryGap");
        gap.managedProperty().bind(gap.textProperty().isNotEmpty());
        gap.visibleProperty().bind(gap.managedProperty());
        source.setId("telemetrySource");
        source.getItems().setAll(Source.values());
        source.setValue(Source.LOG);
        source.accessibleTextProperty().bind(messages.observable("tel.source"));
        minutes.setId("telemetryWindow");
        minutes.getItems().setAll(5, 15, 60, 360, 1440, 10080);
        minutes.setValue(60);
        minutes.accessibleTextProperty().bind(messages.observable("tel.window"));
        text(node, "telemetryNode", "tel.nodeFilter");
        text(queue, "telemetryQueue", "tel.queueFilter");
        text(scrape, "telemetryCredential", "tel.scrape");
        button(refresh, "telemetryRefresh", "tel.refresh", this::start);
        button(
                pause,
                "telemetryPause",
                "tel.pause",
                () -> {
                    stop(true);
                    state = "tel.paused";
                    translate();
                });
        button(
                showQueue,
                "telemetryOpenQueue",
                "tel.openQueue",
                () -> {
                    var row = table.getSelectionModel().getSelectedItem();
                    if (owner != null
                            && owner == sessions.current()
                            && owner.allows("sysQueuedMessageGet")
                            && row != null
                            && !row.queue().isEmpty())
                        open.accept(QueueLocation.message(owner, row.queue()));
                });
        button(
                external,
                "telemetryExternal",
                "tel.external",
                () -> {
                    if (owner != null
                            && owner == sessions.current()
                            && owner.profile().monitoring() != null)
                        try {
                            browser.open(owner.profile().monitoring());
                        } catch (Exception failed) {
                            state = "tel.openFailed";
                            translate();
                        }
                });
        table.getSelectionModel()
                .selectedItemProperty()
                .addListener((obs, b, a) -> updateControls());
        tools.getChildren()
                .addAll(source, minutes, node, queue, scrape, refresh, pause, showQueue, external);
        column("tel.measured", r -> time(r.measured()), 155);
        column("tel.observed", r -> time(r.observed()), 155);
        column("tel.node", TelemetryRows.Row::node, 145);
        column("tel.event", TelemetryRows.Row::title, 140);
        column(
                "tel.rate",
                r ->
                        r.rate() == null
                                ? "—"
                                : java.text.NumberFormat.getNumberInstance(language.getLocale())
                                        .format(r.rate()),
                75);
        column(
                "tel.queue",
                r -> r.queue().isEmpty() ? messages.text("tel.noReference") : r.queue(),
                120);
        column("tel.detail", TelemetryRows.Row::details, 400);
        source.valueProperty()
                .addListener(
                        (obs, b, a) -> {
                            stop(false);
                            gapAt = null;
                            rows.reset();
                            start();
                        });
        minutes.valueProperty()
                .addListener(
                        (obs, b, a) -> {
                            if (!choosingQueue) start();
                        });
        context.addListener(auth);
        language.localeProperty().addListener(locale);
        resetOwner();
    }

    /**
     * Binds an explicit field label and applies changes when Enter is pressed.
     *
     * @param field input control
     * @param id stable control identifier
     * @param key translation for the accessible name and prompt
     */
    private void text(TextField field, String id, String key) {
        field.setId(id);
        field.promptTextProperty().bind(messages.observable(key));
        field.accessibleTextProperty().bind(messages.observable(key));
        field.setPrefColumnCount(10);
        field.setOnAction(e -> start());
    }

    /**
     * Binds an accessible tool command to the active language.
     *
     * @param b button to configure
     * @param id stable control identifier
     * @param key localized action text
     * @param action FX-thread command
     */
    private void button(Button b, String id, String key, Runnable action) {
        b.setId(id);
        b.textProperty().bind(messages.observable(key));
        b.setOnAction(e -> action.run());
    }

    /**
     * Adds a read-only table column whose cell text follows the selected locale.
     *
     * @param key translation for the column name
     * @param value text extracted from each observation
     * @param width initial pixel width
     */
    private void column(String key, Function<TelemetryRows.Row, String> value, int width) {
        TableColumn<TelemetryRows.Row, String> c = new TableColumn<>();
        c.textProperty().bind(messages.observable(key));
        c.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        c.setPrefWidth(width);
        table.getColumns().add(c);
    }

    /**
     * Provides a stable lower tool identity with cancellation on close and discarded restore.
     *
     * @return owned telemetry window
     */
    Dockable dockable() {
        var tab = new Dockable(new DockableId("telemetry"), root);
        tab.titleProperty().bind(messages.observable("telemetry"));
        tab.setOnClosed(this::close);
        tab.setOnDiscarded(this::close);
        return tab;
    }

    /**
     * Opens evidence for one selected queue object on this endpoint.
     *
     * @param id authenticated queue object ID
     * @param inserted known insertion time, or null when omitted by the server
     */
    void followQueue(String id, Instant inserted) {
        queue.setText(id);
        if (inserted != null) {
            long age = Duration.between(inserted, Instant.now()).toMinutes() + 5;
            if (age > minutes.getValue()) {
                int expanded =
                        minutes.getItems().stream()
                                .filter(m -> m >= age)
                                .findFirst()
                                .orElse((int) Math.min(Integer.MAX_VALUE, age));
                choosingQueue = true;
                try {
                    if (!minutes.getItems().contains(expanded)) minutes.getItems().add(expanded);
                    minutes.setValue(expanded);
                } finally {
                    choosingQueue = false;
                }
            }
        }
        Source preferred =
                owner != null
                                && owner.info().edition().equalsIgnoreCase("enterprise")
                                && owner.allows("sysTraceQuery")
                                && owner.allows("sysTraceGet")
                        ? Source.TRACE
                        : Source.LOG;
        if (source.getValue() == preferred) start();
        else source.setValue(preferred);
    }

    /** Clears sensitive and derived state whenever the authenticated identity or grants change. */
    private void resetOwner() {
        stop(false);
        owner = context.getValue();
        scrape.clear();
        queue.clear();
        node.clear();
        lastObserved = null;
        gapAt = null;
        rows.reset();
        table.getItems().clear();
        start();
    }

    /**
     * Classifies the two cancellable HTTP streaming sources.
     *
     * @return whether the selected source is a live stream
     */
    private boolean live() {
        return source.getValue() == Source.LIVE_TRACE || source.getValue() == Source.LIVE_METRICS;
    }

    /**
     * Cancels the actual upstream subscription before invalidating display updates.
     *
     * @param markGap whether interrupting a live stream should add a gap marker
     */
    private void stop(boolean markGap) {
        generation++;
        if(inbox!=null){inbox.close();inbox=null;}
        if (pending != null) {
            if (markGap && live()) gapAt = Instant.now();
            pending.cancel(true);
            pending = null;
        }
        if (markGap && live()) rows.reset();
    }

    /** Starts one source observation against the authenticated endpoint with a fresh generation. */
    private void start() {
        if (closed) return;
        stop(true);
        table.getItems().clear();
        lastObserved = null;
        appliedNode = node.getText().strip();
        appliedQueue = queue.getText().strip();
        appliedWindow = Duration.ofMinutes(minutes.getValue());
        if (owner == null || owner != sessions.current()) {
            state = "profile.locked";
            translate();
            return;
        }
        Source selected = source.getValue();
        long ticket = generation;
        var current = owner;
        state = live() ? "tel.listening" : "tel.loading";
        try {
            var api = sessions.telemetry(current);
            if (live()) {
                var incoming = new TelemetryInbox<TelemetrySnapshot>(32, Platform::runLater, (lost, frames)->{
                    if (!valid(ticket,current)) return;
                    if(lost){gapAt=Instant.now(); rows.reset();}
                    for(var frame:frames)accept(ticket,current,frame,false);
                });
                inbox=incoming;
                pending=api.live(selected,incoming::offer);
            } else if (selected == Source.PROMETHEUS) {
                String header = scrape.getText().isBlank() ? null : scrape.getText();
                pending = api.scrape(() -> header);
            } else pending = api.history(selected, query(selected));
            var raw = pending;
            sessions.read(current, unused -> raw)
                    .whenComplete(
                            (snapshot, error) ->
                                    Platform.runLater(
                                            () -> {
                                                if (!valid(ticket, current)) return;
                                                if (inbox != null) {
                                                    inbox.drain();inbox.close();inbox=null;
                                                }
                                                pending = null;
                                                if (error == null)
                                                    accept(ticket, current, snapshot, true);
                                                else {
                                                    state =
                                                            error.getCause()
                                                                            instanceof
                                                                            ProfileSessions
                                                                                    .AccessDenied
                                                                    ? "tel.FORBIDDEN"
                                                                    : "tel.UNKNOWN";
                                                    lastObserved = Instant.now();
                                                    translate();
                                                }
                                            }));
        } catch (RuntimeException failure) {
            state = "tel.UNKNOWN";
            lastObserved = Instant.now();
        }
        translate();
    }

    /**
     * Constructs only filters supported by the selected Stalwart 1.2.1 registry source.
     *
     * @param selected historical JMAP object source
     * @return query for the selected queue, node and time window
     */
    private JmapQuery query(Source selected) {
        var query = new JmapQuery(128);
        if (selected == Source.LOG)
            return appliedQueue.isEmpty()
                    ? query
                    : query.filter(Map.of("text", TelemetryRows.logQueue(appliedQueue)));
        List<JmapFilter> filters = new ArrayList<>();
        filters.add(
                JmapFilter.condition(
                        Map.of(
                                "timestampIsGreaterThanOrEqual",
                                Instant.now()
                                        .minus(appliedWindow)
                                        .truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
                                        .toString())));
        if (selected == Source.TRACE && !appliedQueue.isEmpty())
            filters.add(JmapFilter.condition(Map.of("queueId", appliedQueue)));
        if (selected == Source.METRIC && appliedNode.matches("[0-9]{1,10}"))
            filters.add(JmapFilter.condition(Map.of("nodeId", Long.parseLong(appliedNode))));
        return query.where(
                filters.size() == 1
                        ? filters.getFirst()
                        : JmapFilter.allOf(filters.toArray(JmapFilter[]::new)));
    }

    /**
     * Checks both the source lifetime and the current authenticated generation before rendering.
     *
     * @param ticket generation that started the read
     * @param snapshot authenticated identity used by the read
     * @return whether its observations still belong to this window
     */
    private boolean valid(long ticket, ProfileSessions.Context snapshot) {
        return !closed && generation == ticket && owner == snapshot && sessions.current() == owner;
    }

    /**
     * Updates the bounded live sample display or replaces the historical snapshot.
     *
     * @param ticket generation that requested this source
     * @param current authenticated context
     * @param snapshot measurements and availability of this source
     * @param terminal true for the final completion of a read or subscription
     */
    private void accept(
            long ticket,
            ProfileSessions.Context current,
            TelemetrySnapshot snapshot,
            boolean terminal) {
        if (!valid(ticket, current)) return;
        lastObserved = snapshot.observedAt();
        var found =
                rows.select(snapshot, appliedWindow, appliedNode, aggregate() ? "" : appliedQueue);
        if (!live()) table.getItems().clear();
        table.getItems().addAll(found);
        var items = table.getItems();
        var cutoff = lastObserved.minus(appliedWindow);
        items.removeIf(
                row -> (row.measured() == null ? row.observed() : row.measured()).isBefore(cutoff));
        if (items.size() > 500) {
            if (live()) items.remove(0, items.size() - 500);
            else items.remove(500, items.size());
            gapAt = lastObserved;
        }
        state = "tel." + snapshot.status();
        if (snapshot.status() == TelemetrySnapshot.Status.UNSUPPORTED
                && source.getValue().enterprise()
                && !snapshot.edition().equalsIgnoreCase("enterprise")) state = "tel.edition";
        if (snapshot.status() == TelemetrySnapshot.Status.GAP) {
            gapAt = lastObserved;
            rows.reset();
        }
        if ((snapshot.status() == TelemetrySnapshot.Status.AVAILABLE
                        || snapshot.status() == TelemetrySnapshot.Status.EMPTY)
                && items.isEmpty())
            state = appliedQueue.isEmpty() || aggregate() ? "tel.EMPTY" : "tel.unmatched";
        if (live() && terminal && snapshot.status() == TelemetrySnapshot.Status.GAP)
            state = "tel.disconnected";
        translate();
    }

    /**
     * Identifies sources whose samples describe a node or series rather than an individual message.
     *
     * @return whether the current source provides aggregate measurements
     */
    private boolean aggregate() {
        return switch (source.getValue()) {
            case METRIC, PROMETHEUS, LIVE_METRICS -> true;
            default -> false;
        };
    }

    /**
     * Formats a source measurement or receipt time in the active locale and time zone.
     *
     * @param value timestamp supplied by the source or adapter, null when absent
     * @return local time or the localized missing-time indication
     */
    private String time(Instant value) {
        return value == null
                ? messages.text("tel.unknownTime")
                : DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
                        .withLocale(language.getLocale())
                        .withZone(ZoneId.systemDefault())
                        .format(value);
    }

    /** Disables actions for removed grants, a disposed stream, or missing profile metadata. */
    private void updateControls() {
        boolean active = owner != null && owner == sessions.current();
        refresh.setDisable(!active);
        pause.setDisable(!active || !live() || pending == null);
        external.setDisable(!active || owner.profile().monitoring() == null);
        var row = table.getSelectionModel().getSelectedItem();
        showQueue.setDisable(
                !active
                        || !owner.allows("sysQueuedMessageGet")
                        || row == null
                        || row.queue().isEmpty());
        boolean credentials = source.getValue() == Source.PROMETHEUS;
        scrape.setVisible(credentials);
        scrape.setManaged(credentials);
    }

    /**
     * Refreshes controls, observation provenance and localized statuses without another request.
     */
    private void translate() {
        source.setConverter(converter(s -> messages.text("tel." + s.name())));
        minutes.setConverter(converter(m -> messages.text("tel.minutes", m)));
        String value = messages.text(state);
        if (owner != null && aggregate() && !appliedQueue.isEmpty())
            value += " · " + messages.text("tel.aggregate");
        if (owner != null)
            value +=
                    " · "
                            + owner.profile().name()
                            + " · "
                            + owner.profile().origin()
                            + " · "
                            + owner.info().edition()
                            + " · "
                            + source.getValue().wire()
                            + (lastObserved == null
                                    ? ""
                                    : " · "
                                            + messages.text("tel.observed")
                                            + " "
                                            + time(lastObserved));
        if ("tel.FORBIDDEN".equals(state) && !source.getValue().permissions().isEmpty())
            value += " · " + String.join(", ", source.getValue().permissions());
        ((StringProperty) view.property("status")).set(value);
        gap.setText(gapAt == null ? "" : messages.text("tel.gapAt", time(gapAt)));
        updateControls();
        table.refresh();
    }

    /**
     * Formats display-only source and time-window choices.
     *
     * @param <T> source or duration value type
     * @param format localized text function
     * @return display-only converter
     */
    private static <T> StringConverter<T> converter(Function<T, String> format) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : format.apply(value);
            }

            @Override
            public T fromString(String value) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** Releases subscription, callbacks, volatile credential and the managed MVVM lifetime. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        stop(false);
        context.removeListener(auth);
        language.localeProperty().removeListener(locale);
        scrape.clear();
        table.getItems().clear();
        root.setUserData(null);
        view.close();
        models.close();
    }
}
