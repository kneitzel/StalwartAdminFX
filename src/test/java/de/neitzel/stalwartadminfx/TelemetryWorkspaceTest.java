package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;

import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.i18n.Localizer;
import de.neitzel.fx.test.*;
import de.neitzel.fx.view.DataGrid;
import de.neitzel.grid.ColumnWidth;
import de.neitzel.grid.MissingFilter;
import de.neitzel.grid.GridCoordinator;
import de.neitzel.grid.GridRow;
import de.neitzel.grid.SortKey;
import de.neitzel.grid.TextFilter;
import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot.Source;

import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/** Exercises telemetry source selection, access feedback and navigation in the docked tool. */
@FxTest
class TelemetryWorkspaceTest {
    /** Creates the fixture for one telemetry workbench test. */
    TelemetryWorkspaceTest() {}

    /**
     * Checks numeric ordering, paging and selection when two events have identical payloads.
     * @param fx fixture that owns the JavaFX application thread
     * @throws Exception if creating, querying or closing the grid on the FX thread fails
     */
    @Test
    void sortsRealRatesAndKeepsRepeatedObservationsDistinct(FxFixture fx) throws Exception {
        Instant at = Instant.parse("2026-11-01T12:00:00Z");
        var rows = List.of(
                new TelemetryRows.Row(1, at, at, "node", "same", "", 10.0, "queue"),
                new TelemetryRows.Row(2, at, at, "node", "same", "", 10.0, "queue"),
                new TelemetryRows.Row(3, null, at, "node", "other", "", 2.0, ""));
        var grid = fx.call(() -> {
            var language = new Localizer(Locale.GERMAN, Locale.ENGLISH,
                    new Localizer.Catalog(Workspace.class, "Workbench"));
            var view = TelemetryGrid.create(language.forClass(Workspace.class), rows,
                    instant -> Objects.toString(instant, "—"));
            view.setPageSize(2);
            view.setSort(new SortKey("rate", SortKey.Direction.ASCENDING));
            return view;
        });
        try {
            fx.await("rates are sorted numerically", () -> {
                var state = grid.stateProperty().get();
                return state.phase() == GridCoordinator.Phase.READY
                        && state.result().rows().stream().map(GridRow::key).toList().equals(List.of(3L, 1L));
            });
            fx.run(grid::next);
            fx.await("second identical event appears on the next page", () -> {
                var state = grid.stateProperty().get();
                return state.phase() == GridCoordinator.Phase.READY
                        && state.result().rows().stream().map(GridRow::key).toList().equals(List.of(2L));
            });
            fx.run(() -> grid.setFilters(List.of(new TextFilter("event", TextFilter.Operator.EQUALS, "same", true))));
            fx.await("text filter restores both matching events on page one", () -> {
                var state = grid.stateProperty().get();
                return state.phase() == GridCoordinator.Phase.READY
                        && state.result().rows().stream().map(GridRow::key).toList().equals(List.of(1L, 2L));
            });
            fx.run(() -> {
                grid.select(2L);
                assertSame(rows.get(1), grid.selectedElementProperty().get());
            });
        } finally {
            fx.run(grid::close);
        }
    }

    /** Dockable identifier for the telemetry tool under test. */
    static final DockableId TOOL = new DockableId("telemetry");

    /**
     * Sends the configured telemetry JSON to the requesting HTTP client.
     *
     * @param e incoming HTTP exchange
     * @param value telemetry response to serialize as JSON
     * @throws IOException if the HTTP response cannot be written
     */
    static void json(HttpExchange e, Object value) throws IOException {
        try (e) {
            var body = new Gson().toJson(value).getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, body.length);
            e.getResponseBody().write(body);
        }
    }

    /**
     * Opens the bottom telemetry tool through the desktop command.
     *
     * @param app workbench owning the docked tools
     * @param stage stage displaying the workbench
     * @return content of the telemetry dockable
     */
    static Parent open(Workspace app, Stage stage) {
        var bar = (MenuBar) ((BorderPane) stage.getScene().getRoot()).getTop();
        bar.getMenus().stream()
                .flatMap(m -> m.getItems().stream())
                .filter(i -> "telemetry".equals(i.getId()))
                .findFirst()
                .orElseThrow()
                .fire();
        return (Parent) app.docking().findDockable(TOOL).orElseThrow().getContent();
    }

    /**
     * Finds the grid belonging to this telemetry dockable.
     * @param panel root of the dockable
     * @return grid for the active session
     */
    @SuppressWarnings("unchecked")
    private static DataGrid<Long, TelemetryRows.Row> grid(Parent panel) {
        return (DataGrid<Long, TelemetryRows.Row>) panel.lookup("#telemetryRows");
    }

    /**
     * Reads the completed page visible to the operator.
     * @param panel root of the telemetry dockable
     * @return displayed observations, empty while a request is outstanding
     */
    static List<TelemetryRows.Row> displayed(Parent panel) {
        var state = grid(panel).stateProperty().get();
        return state.phase() == GridCoordinator.Phase.READY
                ? state.result().rows().stream().map(GridRow::model).toList() : List.of();
    }

    /**
     * Selects the requested telemetry source in the visible tool.
     *
     * @param panel root of the telemetry tool
     * @param value telemetry source to select
     */
    @SuppressWarnings("unchecked")
    static void source(Parent panel, Source value) {
        ((ComboBox<Source>) panel.lookup("#telemetrySource")).setValue(value);
    }

    /**
     * Reads source status from the telemetry panel.
     *
     * @param panel root of the telemetry tool
     * @return displayed source status
     */
    static String status(Parent panel) {
        return ((Label) panel.lookup("#telemetryStatus")).getText();
    }

    /**
     * Checks each telemetry source reports its own access state on a Community server.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void communityShowsIndependentSourceStatesInBottomDock(FxFixture fx, @TempDir Path dir)
            throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysLogQuery")) {
            server.server.createContext(
                    "/api/account",
                    e ->
                            json(
                                    e,
                                    Map.of(
                                            "permissions",
                                            List.of("sysLogQuery", "sysLogGet"),
                                            "edition",
                                            "community",
                                            "locale",
                                            "en")));
            var mode = new java.util.concurrent.atomic.AtomicReference<>("notConfigured");
            server.server.createContext(
                    "/jmap/",
                    e -> {
                        var method =
                                com.google.gson.JsonParser.parseString(
                                                new String(
                                                        e.getRequestBody().readAllBytes(),
                                                        StandardCharsets.UTF_8))
                                        .getAsJsonObject()
                                        .getAsJsonArray("methodCalls")
                                        .get(0)
                                        .getAsJsonArray();
                        String reply = mode.get();
                        String name = "empty".equals(reply) ? method.get(0).getAsString() : "error";
                        Object result =
                                switch (reply) {
                                    case "empty" ->
                                            Map.of(
                                                    "accountId",
                                                    "a",
                                                    "position",
                                                    0,
                                                    "queryState",
                                                    "s",
                                                    "ids",
                                                    List.of());
                                    case "denied" -> Map.of("type", "forbidden");
                                    case "unknown" -> Map.of("type", "serverUnavailable");
                                    default ->
                                            Map.of(
                                                    "type",
                                                    "invalidArguments",
                                                    "description",
                                                    "No log tracers configured on the server");
                                };
                        json(
                                e,
                                Map.of(
                                        "sessionState",
                                        "s",
                                        "methodResponses",
                                        List.of(
                                                List.of(
                                                        name,
                                                        result,
                                                        method.get(2).getAsString()))));
                    });
            var profile =
                    new ServerProfile(
                            UUID.randomUUID(),
                            "node",
                            "",
                            server.origin,
                            ServerProfile.Method.API_KEY,
                            "");
            new ServerProfiles(dir).save(profile);
            Stage stage = fx.call(Stage::new);
            var app =
                    fx.call(
                            () -> {
                                var workspace =
                                        new Workspace(
                                                stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                                stage.show();
                                return workspace;
                            });
            try {
                var panel = fx.call(() -> open(app, stage));
                fx.run(
                        () -> {
                            ((PasswordField) stage.getScene().lookup("#profileKey"))
                                    .setText("fixtureKey");
                            ((Button) stage.getScene().lookup("#profileConnect")).fire();
                        });
                fx.await(
                        "explicitly absent file tracer",
                        () -> status(panel).contains("file tracer"));
                for (var state :
                        Map.of(
                                        "denied",
                                        "Permission",
                                        "unknown",
                                        "could not be determined",
                                        "empty",
                                        "No observations")
                                .entrySet()) {
                    mode.set(state.getKey());
                    fx.run(() -> ((Button) panel.lookup("#telemetryRefresh")).fire());
                    fx.await(state.getKey(), () -> status(panel).contains(state.getValue()));
                }
                fx.run(() -> source(panel, Source.TRACE));
                fx.await(
                        "edition separate from empty and denied",
                        () -> status(panel).contains("Enterprise"));
                fx.run(() -> ((Button) stage.getScene().lookup("#profileLogout")).fire());
                fx.await(
                        "old observations cleared",
                        () ->
                                displayed(panel).isEmpty()
                                        && !status(panel).contains("Enterprise"));
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Signs in to a fixture profile and waits for the desktop session to become usable.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param stage stage displaying the workbench
     * @param dir isolated directory for the test workspace and its files
     * @param profile server profile to authenticate
     * @return authenticated desktop workbench
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    static Workspace login(FxFixture fx, Stage stage, Path dir, ServerProfile profile)
            throws Exception {
        new ServerProfiles(dir).save(profile);
        var workspace =
                fx.call(
                        () -> {
                            var w = new Workspace(stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                            stage.show();
                            ((PasswordField) stage.getScene().lookup("#profileKey"))
                                    .setText("fixtureKey");
                            ((Button) stage.getScene().lookup("#profileConnect")).fire();
                            return w;
                        });
        fx.await("authenticated", () -> workspace.sessions().current() != null);
        return workspace;
    }

    /**
     * Follows a queued delivery to its node-specific log event and back to the same message.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void followsQueueToExactNodeEventAndBack(FxFixture fx, @TempDir Path dir) throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysLogGet")) {
            server.server.createContext(
                    "/api/account",
                    e ->
                            json(
                                    e,
                                    Map.of(
                                            "permissions",
                                            List.of(
                                                    "sysLogGet",
                                                    "sysLogQuery",
                                                    "sysQueuedMessageGet",
                                                    "sysQueuedMessageQuery"),
                                            "edition",
                                            "community",
                                            "locale",
                                            "en")));
            var exactQuery = new java.util.concurrent.atomic.AtomicBoolean();
            server.server.createContext(
                    "/jmap/",
                    e -> {
                        var c =
                                com.google.gson.JsonParser.parseString(
                                                new String(
                                                        e.getRequestBody().readAllBytes(),
                                                        StandardCharsets.UTF_8))
                                        .getAsJsonObject()
                                        .getAsJsonArray("methodCalls")
                                        .get(0)
                                        .getAsJsonArray();
                        var name = c.get(0).getAsString();
                        var args = c.get(1).getAsJsonObject();
                        Object result =
                                switch (name) {
                                    case "x:QueuedMessage/query" ->
                                            Map.of(
                                                    "accountId",
                                                    "a",
                                                    "queryState",
                                                    "s",
                                                    "position",
                                                    0,
                                                    "total",
                                                    1,
                                                    "ids",
                                                    List.of("singleton"));
                                    case "x:QueuedMessage/get" ->
                                            Map.of(
                                                    "accountId",
                                                    "a",
                                                    "state",
                                                    "s",
                                                    "list",
                                                    List.of(
                                                            Map.of(
                                                                    "id",
                                                                    "singleton",
                                                                    "recipients",
                                                                    Map.of(
                                                                            "one@example.org",
                                                                            Map.of(
                                                                                    "status",
                                                                                    Map.of(
                                                                                            "@type",
                                                                                            "TemporaryFailure"))))));
                                    case "x:Log/query" -> {
                                        if (args.has("filter")
                                                && "20080258862541"
                                                        .equals(
                                                                args.getAsJsonObject("filter")
                                                                        .get("text")
                                                                        .getAsString()))
                                            exactQuery.set(true);
                                        yield Map.of(
                                                "accountId",
                                                "a",
                                                "position",
                                                0,
                                                "queryState",
                                                "0",
                                                "ids",
                                                args.has("anchor")
                                                        ? List.of()
                                                        : List.of("l1", "l2"));
                                    }
                                    case "x:Log/get" ->
                                            Map.of(
                                                    "accountId",
                                                    "a",
                                                    "state",
                                                    "s",
                                                    "list",
                                                    List.of(
                                                            Map.of(
                                                                    "id",
                                                                    "l1",
                                                                    "event",
                                                                    "delivery.failed",
                                                                    "timestamp",
                                                                    java.time.Instant.now()
                                                                            .toString(),
                                                                    "details",
                                                                    "queueId = 20080258862541,"
                                                                        + " reason = temporary"),
                                                            Map.of(
                                                                    "id",
                                                                    "l2",
                                                                    "event",
                                                                    "another",
                                                                    "timestamp",
                                                                    java.time.Instant.now()
                                                                            .toString(),
                                                                    "details",
                                                                    "queueId = 200802588625419")));
                                    default -> throw new AssertionError(name);
                                };
                        json(
                                e,
                                Map.of(
                                        "sessionState",
                                        "s",
                                        "methodResponses",
                                        List.of(List.of(name, result, c.get(2).getAsString()))));
                    });
            Stage stage = fx.call(Stage::new);
            var app =
                    login(
                            fx,
                            stage,
                            dir,
                            new ServerProfile(
                                    UUID.randomUUID(),
                                    "node",
                                    "",
                                    server.origin,
                                    ServerProfile.Method.API_KEY,
                                    ""));
            try {
                fx.run(() -> ((Button) stage.getScene().lookup("#openQueue")).fire());
                fx.await(
                        "queue entry",
                        () ->
                                !((TableView<?>) stage.getScene().lookup("#queueMessages"))
                                        .getItems()
                                        .isEmpty());
                var detail =
                        fx.call(
                                () -> {
                                    ((TableView<?>) stage.getScene().lookup("#queueMessages"))
                                            .getSelectionModel()
                                            .selectFirst();
                                    ((Button) stage.getScene().lookup("#queueOpen")).fire();
                                    return (Parent)
                                            app.docking()
                                                    .findDockable(
                                                            new DockableId(
                                                                    QueueLocation.message(
                                                                            app.sessions()
                                                                                    .current(),
                                                                            "singleton")))
                                                    .orElseThrow()
                                                    .getContent();
                                });
                fx.await("recipient details", () -> !detail.lookup("#queueEvents").isDisabled());
                var panel =
                        fx.call(
                                () -> {
                                    ((Button) detail.lookup("#queueEvents")).fire();
                                    return (Parent)
                                            app.docking()
                                                    .findDockable(TOOL)
                                                    .orElseThrow()
                                                    .getContent();
                                });
                fx.await(
                        "exact queue correlation",
                        () ->
                                exactQuery.get()
                                        && displayed(panel)
                                                        .size()
                                                == 1);
                fx.run(
                        () -> {
                            var row = displayed(panel).getFirst();
                            grid(panel).select(row.sequence());
                            assertEquals("delivery.failed", row.title());
                            assertFalse(panel.lookup("#telemetryOpenQueue").isDisabled());
                            ((Button) panel.lookup("#telemetryOpenQueue")).fire();
                        });
                fx.run(() -> source(panel, Source.PROMETHEUS));
                fx.await(
                        "aggregates do not claim a queue relation",
                        () -> status(panel).contains("no individual queue"));
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Pauses and resumes an Enterprise stream and observes reconnection and upstream closure.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void liveEnterpriseStreamPausesReconnectsAndClosesUpstream(FxFixture fx, @TempDir Path dir)
            throws Exception {
        try (var server = new ProfileSessionsTest.Server("liveTracing")) {

            server.server.createContext(
                    "/api/account",
                    e ->
                            json(
                                    e,
                                    Map.of(
                                            "permissions",
                                            List.of("liveTracing"),
                                            "edition",
                                            "enterprise",
                                            "locale",
                                            "en")));
            var starts = new java.util.concurrent.atomic.AtomicInteger();
            var closed = new java.util.concurrent.atomic.AtomicInteger();
            server.server.createContext(
                    "/api/live/tracing",
                    e -> {
                        try (e) {
                            e.getResponseHeaders().set("Content-Type", "text/event-stream");
                            e.sendResponseHeaders(200, 0);
                            starts.incrementAndGet();
                            String event =
                                    "event: trace\n"
                                        + "data:"
                                        + " [{\"event\":\"delivery.failed\",\"keyValues\":[{\"key\":\"queueId\",\"value\":{\"@type\":\"UnsignedInt\",\"value\":20080258862541}}]}]\n\n";
                            while (true) {
                                e.getResponseBody().write(event.getBytes(StandardCharsets.UTF_8));
                                e.getResponseBody().flush();
                                try {
                                    Thread.sleep(30);
                                } catch (InterruptedException stop) {
                                    break;
                                }
                            }
                        } catch (IOException ended) {
                        } finally {
                            closed.incrementAndGet();
                        }
                    });
            Stage stage = fx.call(Stage::new);
            var app =
                    login(
                            fx,
                            stage,
                            dir,
                            new ServerProfile(
                                    UUID.randomUUID(),
                                    "enterprise",
                                    "",
                                    server.origin,
                                    ServerProfile.Method.API_KEY,
                                    ""));
            try {
                var panel = fx.call(() -> open(app, stage));
                fx.run(() -> source(panel, Source.LIVE_TRACE));
                fx.await(
                        "SSE observations",
                        () ->
                                starts.get() == 1
                                        && !displayed(panel)
                                                .isEmpty());
                fx.run(() -> ((Button) panel.lookup("#telemetryPause")).fire());
                fx.await(
                        "upstream paused",
                        () ->
                                closed.get() == 1
                                        && ((Label) panel.lookup("#telemetryGap"))
                                                .getText()
                                                .contains("Data gap"));
                fx.run(() -> ((Button) panel.lookup("#telemetryRefresh")).fire());
                fx.await(
                        "reconnected with gap visible",
                        () ->
                                starts.get() == 2
                                        && status(panel).contains("Observations available")
                                        && !((Label) panel.lookup("#telemetryGap"))
                                                .getText()
                                                .isEmpty());
                fx.run(() -> app.docking().requestTabClose(TOOL));
                fx.await(
                        "upstream closed with dockable",
                        () -> closed.get() == 2 && app.docking().findDockable(TOOL).isEmpty());
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Checks authenticated scraping and prevents negative rates after a counter reset.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void scrapeRefreshUsesDedicatedCredentialAndNeverDisplaysNegativeRate(
            FxFixture fx, @TempDir Path dir) throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysLogGet")) {
            var counter = new java.util.concurrent.atomic.AtomicInteger(10);
            var header = new java.util.concurrent.atomic.AtomicReference<String>();
            server.server.createContext(
                    "/metrics/prometheus",
                    e -> {
                        try (e) {
                            header.set(e.getRequestHeaders().getFirst("Authorization"));
                            var b =
                                    ("# TYPE count_total counter\ncount_total "
                                                    + counter.get()
                                                    + "\n")
                                            .getBytes(StandardCharsets.UTF_8);
                            e.sendResponseHeaders(200, b.length);
                            e.getResponseBody().write(b);
                        }
                    });
            Stage stage = fx.call(Stage::new);
            var app =
                    login(
                            fx,
                            stage,
                            dir,
                            new ServerProfile(
                                    UUID.randomUUID(),
                                    "node",
                                    "",
                                    server.origin,
                                    ServerProfile.Method.API_KEY,
                                    ""));
            try {
                var panel = fx.call(() -> open(app, stage));
                fx.run(() -> source(panel, Source.PROMETHEUS));
                fx.await("first anonymous scrape", () -> displayed(panel).size() == 1);
                assertNull(header.get());
                fx.run(
                        () -> {
                            counter.set(20);
                            ((PasswordField) panel.lookup("#telemetryCredential"))
                                    .setText("Basic dedicated");
                            ((Button) panel.lookup("#telemetryRefresh")).fire();
                        });
                fx.await(
                        "derived counter rate",
                        () ->
                                displayed(panel).size() == 1
                                        && displayed(panel).getFirst().rate()
                                                != null);
                assertEquals("Basic dedicated", header.get());
                fx.run(
                        () -> {
                            counter.set(2);
                            ((Button) panel.lookup("#telemetryRefresh")).fire();
                        });
                fx.await(
                        "restart begins new series",
                        () ->
                                displayed(panel).size() == 1
                                        && displayed(panel).getFirst().rate()
                                                == null);
                var order = List.of("event", "measured", "observed", "rate", "queue", "detail", "node");
                fx.run(() -> {
                    var view = grid(panel);
                    view.setColumnOrder(order);
                    view.setColumnVisible("node", false);
                    view.setColumnWidth("event", new ColumnWidth.Explicit(240));
                    view.setFilters(List.of(new MissingFilter("queue", true)));
                });
                fx.await("missing queue reference matches the sample", () -> displayed(panel).size() == 1);
                fx.run(() -> {
                    var bar = (MenuBar) ((BorderPane) stage.getScene().getRoot()).getTop();
                    bar.getMenus().stream().flatMap(menu -> menu.getItems().stream())
                            .filter(item -> "german".equals(item.getId())).findFirst().orElseThrow().fire();
                });
                fx.await("same filter after language switch", () ->
                        Locale.GERMAN.equals(grid(panel).getLocale()) && displayed(panel).size() == 1);
                fx.run(() -> {
                    var setup = grid(panel).snapshotSetup();
                    assertEquals(List.of(new MissingFilter("queue", true)), setup.filters());
                    assertEquals(order, setup.columns().stream().map(c -> c.id()).toList());
                    assertEquals(new ColumnWidth.Explicit(240), setup.columns().getFirst().width());
                    assertFalse(grid(panel).isColumnVisible("node"));
                });
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Opens a configured history link only on explicit user action in the owning profile.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void configuredHistoryLinkIsProfileBoundAndOpensOnlyOnUserAction(
            FxFixture fx, @TempDir Path dir) throws Exception {
        java.net.URI dashboard = java.net.URI.create("https://monitor.example.test/d/stalwart");
        try (var server = new ProfileSessionsTest.Server("sysLogGet")) {
            var profile =
                    new ServerProfile(
                            UUID.randomUUID(),
                            "node",
                            "",
                            server.origin,
                            ServerProfile.Method.API_KEY,
                            "",
                            dashboard);
            new ServerProfiles(dir).save(profile);
            assertEquals(dashboard, new ServerProfiles(dir).all().getFirst().monitoring());
            var opened = new java.util.concurrent.CopyOnWriteArrayList<java.net.URI>();
            Stage stage = fx.call(Stage::new);
            var app =
                    fx.call(
                            () -> {
                                var w =
                                        new Workspace(
                                                stage,
                                                new WorkspaceFiles(dir),
                                                Locale.ENGLISH,
                                                java.util.concurrent.Executors
                                                        .newSingleThreadExecutor(),
                                                CredentialVault.system(),
                                                opened::add);
                                stage.show();
                                ((PasswordField) stage.getScene().lookup("#profileKey"))
                                        .setText("fixtureKey");
                                ((Button) stage.getScene().lookup("#profileConnect")).fire();
                                return w;
                            });
            try {
                fx.await("authenticated", () -> app.sessions().current() != null);
                var panel = fx.call(() -> open(app, stage));
                fx.run(
                        () -> {
                            assertTrue(opened.isEmpty());
                            ((Button) panel.lookup("#telemetryExternal")).fire();
                        });
                assertEquals(List.of(dashboard), opened);
                fx.run(() -> ((Button) stage.getScene().lookup("#profileLogout")).fire());
                fx.await(
                        "disconnected external link disabled",
                        () -> panel.lookup("#telemetryExternal").isDisabled());
            } finally {
                fx.run(stage::hide);
            }
        }
    }
}
