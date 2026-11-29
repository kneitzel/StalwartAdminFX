package de.neitzel.stalwartadminfx;

import de.neitzel.fx.docking.*;
import de.neitzel.fx.i18n.*;
import de.neitzel.fx.view.*;
import de.neitzel.grid.MemoryColumn;
import de.neitzel.net.jmap.core.*;
import de.neitzel.net.jmap.stalwart.management.*;
import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot.Source;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.*;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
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
    /** Owns the active authenticated client and its cancellation boundary. */
    private final ProfileSessions sessions;
    /** Publishes identity and permission changes on the FX thread. */
    private final ObservableValue<ProfileSessions.Context> context;
    /** Supplies the locale used for times, rates and column labels. */
    private final Localizer language;
    /** Resolves translated workbench messages. */
    private final Messages messages;
    /** Opens the external monitoring dashboard configured for the active profile. */
    private final ProfileSessions.Browser browser;
    /** Navigates to a queue editor in the authenticated namespace. */
    private final Consumer<String> open;
    /** Owns the view models created for the FXML document. */
    private final ViewModelContext models = new ViewModelContext();
    /** Owns bindings between the telemetry document and its controls. */
    private final LoadedView view;
    /** Dockable content and lookup root for the FXML controls. */
    private final VBox root;
    /** Hosts the localized grid for the current session. */
    private final StackPane gridHost;
    /** Displays the retained observations, with stable keys across page and sort changes. */
    private DataGrid<Long, TelemetryRows.Row> table;
    /** Source-ordered history, bounded independently of the displayed sort and page. */
    private final ObservableList<TelemetryRows.Row> observations = FXCollections.observableArrayList();
    /** Displays the last known interruption in observation coverage. */
    private final Label gap;
    /** Selects the Stalwart observation endpoint. */
    private final ComboBox<Source> source = new ComboBox<>();
    /** Selects the duration of visible history in minutes. */
    private final ComboBox<Integer> minutes = new ComboBox<>();
    /** Holds the draft node filter until the next read. */
    private final TextField node = new TextField();
    /** Holds the queue identifier to correlate on the next read. */
    private final TextField queue = new TextField();
    /** Holds a dedicated scrape credential only for the active session. */
    private final PasswordField scrape = new PasswordField();
    /** Starts a fresh observation with the current filters. */
    private final Button refresh = new Button();
    /** Stops the live subscription while retaining its visible samples. */
    private final Button pause = new Button();
    /** Opens the configured dashboard for this profile. */
    private final Button external = new Button();
    /** Opens the selected observation’s verified queue reference. */
    private final Button showQueue = new Button();
    /** Projects wire observations and retains comparable counter baselines. */
    private final TelemetryRows rows = new TelemetryRows();
    /** Invalidates the previous identity’s reads and visible rows. */
    private final InvalidationListener auth = ignored -> resetOwner();
    /** Rebuilds translated headings and formatted cells after a locale change. */
    private final InvalidationListener locale = ignored -> {
        rebuildGrid(true);
        translate();
    };
    /** Cancellable read or stream completion for the active source. */
    private CompletableFuture<TelemetrySnapshot> pending;
    /** Coalesces deliveries from the current live subscription onto the FX thread. */
    private TelemetryInbox<TelemetrySnapshot> inbox;
    /** Invalidates callbacks belonging to a superseded source. */
    private long generation;
    /** Prevents reads or callbacks after the dockable closes. */
    private boolean closed;
    /** Suppresses an intermediate read while applying a queue correlation. */
    private boolean choosingQueue;
    /** Translation key for the latest access or observation outcome. */
    private String state = "profile.locked";
    /** Receipt time of the most recently accepted observation. */
    private Instant lastObserved;
    /** Time of the most recently detected gap in coverage. */
    private Instant gapAt;
    /** Authenticated context that owns the displayed data. */
    private ProfileSessions.Context owner;
    /** Exact node filter captured when the current request started. */
    private String appliedNode = "";
    /** Queue ID captured when the current request started. */
    private String appliedQueue = "";
    /** History interval captured when the current request started. */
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
        gridHost = (StackPane) root.lookup("#telemetryGridHost");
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
                    var row = table.selectedElementProperty().get();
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
        tools.getChildren()
                .addAll(source, minutes, node, queue, scrape, refresh, pause, showQueue, external);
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
     * Builds the local query grid for the active identity or locale.
     * @param keepQuery restore sorting, filters and paging across a language change
     */
    private void rebuildGrid(boolean keepQuery) {
        var query = keepQuery && table != null ? table.stateProperty().get().requested() : null;
        Long selected = keepQuery && table != null ? table.selectedKeyProperty().get() : null;
        if (table != null) table.close();
        table = new DataGrid<>();
        table.setId("telemetryRows");
        table.setKeyFactory(TelemetryRows.Row::sequence);
        table.setItems(observations);
        var display = new LinkedHashMap<String, Function<TelemetryRows.Row, String>>();
        column(display, "measured", "measuredSeconds", MemoryColumn.Kind.DECIMAL, 155, r -> time(r.measured()));
        column(display, "observed", "observedSeconds", MemoryColumn.Kind.DECIMAL, 155, r -> time(r.observed()));
        column(display, "node", "node", MemoryColumn.Kind.TEXT, 145, TelemetryRows.Row::node);
        column(display, "event", "title", MemoryColumn.Kind.TEXT, 140, TelemetryRows.Row::title);
        column(display, "rate", "rate", MemoryColumn.Kind.DECIMAL, 75, r -> r.rate() == null
                ? "—" : java.text.NumberFormat.getNumberInstance(language.getLocale()).format(r.rate()));
        column(display, "queue", "queue", MemoryColumn.Kind.TEXT, 120, r -> r.queue().isEmpty()
                ? messages.text("tel.noReference") : r.queue());
        column(display, "detail", "details", MemoryColumn.Kind.TEXT, 400, TelemetryRows.Row::details);
        table.setRowFactory(row -> {
            var cells = new LinkedHashMap<String, Region>();
            var box = new HBox();
            display.forEach((id, text) -> {
                var label = new Label(text.apply(row));
                cells.put(id, label);
                box.getChildren().add(label);
            });
            return new ResultRow(box, cells, () -> {});
        });
        table.selectedElementProperty().addListener((obs, old, current) -> updateControls());
        gridHost.getChildren().setAll(table);
        table.initialize();
        if (query == null) {
            table.load();
        } else {
            table.setFilters(query.filters());
            if (!query.sort().isEmpty()) table.setSort(query.sort().getFirst());
            table.setPageRequest(query.page());
            if (selected != null) table.select(selected);
        }
    }

    /**
     * Pairs a localized cell renderer with a typed grid attribute for sorting and filtering.
     * @param display column renderers in header order
     * @param id stable column ID and translation suffix
     * @param attribute public row accessor for the query value
     * @param kind scalar type of the query value
     * @param width initial column width in pixels
     * @param text localized cell projection
     */
    private void column(Map<String, Function<TelemetryRows.Row, String>> display, String id,
            String attribute, MemoryColumn.Kind kind, int width, Function<TelemetryRows.Row, String> text) {
        var column = new DataGridColumn();
        column.setId(id);
        column.setHeader(messages.text("tel." + id));
        column.setAttribute(attribute);
        column.setKind(kind);
        column.setMinimumWidth(55);
        column.setWidth(width);
        table.getColumns().add(column);
        display.put(id, text);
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
        observations.clear();
        rebuildGrid(false);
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
        observations.clear();
        table.first();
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
        var items = live() ? new ArrayList<>(observations) : new ArrayList<TelemetryRows.Row>();
        items.addAll(found);
        var cutoff = lastObserved.minus(appliedWindow);
        items.removeIf(
                row -> (row.measured() == null ? row.observed() : row.measured()).isBefore(cutoff));
        if (items.size() > 500) {
            if (live()) items.subList(0, items.size() - 500).clear();
            else items.subList(500, items.size()).clear();
            gapAt = lastObserved;
        }
        observations.setAll(items);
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
        var row = table.selectedElementProperty().get();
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
        table.close();
        observations.clear();
        root.setUserData(null);
        view.close();
        models.close();
    }
}
