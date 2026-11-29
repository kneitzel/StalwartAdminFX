package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;

import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.test.FxFixture;
import de.neitzel.fx.test.FxTest;

import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableView;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Exercises queue paging, permission feedback and the identity of an open message editor. */
@FxTest
class QueueWorkspaceTest {
    /** Creates the fixture for one queue workbench test. */
    QueueWorkspaceTest() {}

    /**
     * Writes a JSON reply to the requesting queue client.
     *
     * @param exchange incoming HTTP exchange
     * @param body JSON payload returned to the queue client
     * @throws IOException if the HTTP response cannot be written
     */
    private static void json(HttpExchange exchange, Object body) throws IOException {
        try (exchange) {
            byte[] data = new Gson().toJson(body).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
        }
    }

    /**
     * Checks an open message retains its identity as its delivery attempts change.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void openMessageKeepsObjectIdentityWhenDeliveriesChange(FxFixture fx, @TempDir Path dir)
            throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysQueuedMessageQuery")) {
            var removed = new AtomicBoolean();
            server.server.createContext(
                    "/api/account",
                    exchange ->
                            json(
                                    exchange,
                                    Map.of(
                                            "permissions",
                                            List.of("sysQueuedMessageQuery", "sysQueuedMessageGet"),
                                            "edition",
                                            "community",
                                            "locale",
                                            "en")));
            server.server.createContext(
                    "/jmap/",
                    exchange -> {
                        var req =
                                JsonParser.parseString(
                                                new String(
                                                        exchange.getRequestBody().readAllBytes(),
                                                        StandardCharsets.UTF_8))
                                        .getAsJsonObject()
                                        .getAsJsonArray("methodCalls")
                                        .get(0)
                                        .getAsJsonArray();
                        String method = req.get(0).getAsString();
                        Object data =
                                method.endsWith("/query")
                                        ? Map.of(
                                                "accountId",
                                                "a",
                                                "queryState",
                                                "one",
                                                "position",
                                                0,
                                                "total",
                                                1,
                                                "ids",
                                                List.of("mail1"))
                                        : Map.of(
                                                "accountId",
                                                "a",
                                                "notFound",
                                                removed.get() ? List.of("mail1") : List.of(),
                                                "list",
                                                removed.get()
                                                        ? List.of()
                                                        : List.of(
                                                                Map.of(
                                                                        "id",
                                                                        "mail1",
                                                                        "returnPath",
                                                                        "sender@example.test",
                                                                        "recipients",
                                                                        Map.of(
                                                                                "a@example.test",
                                                                                Map.of(
                                                                                        "status",
                                                                                        Map.of(
                                                                                                "@type",
                                                                                                "TemporaryFailure",
                                                                                                "errorMessage",
                                                                                                "Retry"
                                                                                                    + " later"),
                                                                                        "retryDue",
                                                                                        "2026-12-01T12:00:00Z"),
                                                                                "b@example.test",
                                                                                Map.of(
                                                                                        "status",
                                                                                        Map.of(
                                                                                                "@type",
                                                                                                "Completed",
                                                                                                "responseCode",
                                                                                                250))))));
                        json(
                                exchange,
                                Map.of(
                                        "sessionState",
                                        "s",
                                        "methodResponses",
                                        List.of(List.of(method, data, req.get(2).getAsString()))));
                    });
            new ServerProfiles(dir).save(server.profile());
            Stage stage = fx.call(Stage::new);
            Workspace app =
                    fx.call(
                            () -> {
                                var workspace =
                                        new Workspace(
                                                stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                                stage.show();
                                ((PasswordField) stage.getScene().lookup("#profileKey"))
                                        .setText("fixtureKey");
                                ((Button) stage.getScene().lookup("#profileConnect")).fire();
                                return workspace;
                            });
            try {
                fx.await("queue login", () -> app.sessions().current() != null);
                fx.run(() -> ((Button) stage.getScene().lookup("#openQueue")).fire());
                fx.await(
                        "queue page",
                        () ->
                                stage.getScene().lookup("#queueMessages")
                                                instanceof TableView<?> table
                                        && table.getItems().size() == 1);
                fx.run(
                        () -> {
                            ((TableView<?>) stage.getScene().lookup("#queueMessages"))
                                    .getSelectionModel()
                                    .select(0);
                            ((Button) stage.getScene().lookup("#queueOpen")).fire();
                        });
                DockableId id =
                        fx.call(
                                () ->
                                        new DockableId(
                                                QueueLocation.message(
                                                        app.sessions().current(), "mail1")));
                var detail =
                        fx.call(
                                () ->
                                        (Parent)
                                                app.docking()
                                                        .findDockable(id)
                                                        .orElseThrow()
                                                        .getContent());
                fx.await(
                        "two recipients",
                        () ->
                                ((TableView<?>) detail.lookup("#queueRecipients")).getItems().size()
                                        == 2);
                fx.run(
                        () -> {
                            var table = (TableView<?>) detail.lookup("#queueRecipients");
                            var displayed = new java.util.HashMap<String, java.util.List<?>>();
                            for (int i = 0; i < 2; i++) {
                                final int row = i;
                                var cells =
                                        table.getColumns().stream()
                                                .map(c -> c.getCellData(row))
                                                .toList();
                                displayed.put(cells.getFirst().toString(), cells);
                            }
                            assertTrue(displayed.get("a@example.test").contains("Retry later"));
                            assertTrue(displayed.get("b@example.test").contains("Unknown"));
                            assertFalse(displayed.get("b@example.test").contains("Retry later"));
                        });
                removed.set(true);
                fx.run(() -> ((Button) detail.lookup("#queueRefresh")).fire());
                fx.await(
                        "removed object explained",
                        () ->
                                ((Label) detail.lookup("#queueStatus"))
                                        .getText()
                                        .contains("left the queue"));
                fx.run(
                        () -> {
                            assertTrue(
                                    ((TableView<?>) detail.lookup("#queueRecipients"))
                                            .getItems()
                                            .isEmpty());
                            ((Button) stage.getScene().lookup("#profileLogout")).fire();
                            assertFalse(
                                    app.docking()
                                            .findDockable(id)
                                            .orElseThrow()
                                            .getTitle()
                                            .contains("mail1"));
                            assertFalse(
                                    ((Label) detail.lookup("#areaAccess"))
                                            .getText()
                                            .contains("community"));
                        });
            } finally {
                fx.run(stage::hide);
            }
        }
    }

    /**
     * Loads only the requested page of messages and distinguishes an empty queue from denied access.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void pagesLoadOnlyTheirMessagesAndSeparateEmptyFromDenied(FxFixture fx, @TempDir Path dir)
            throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysQueuedMessageQuery")) {
            var fetched = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
            var deny = new AtomicBoolean();
            var httpStatus = new java.util.concurrent.atomic.AtomicInteger(200);
            var all = java.util.stream.IntStream.rangeClosed(1, 26).mapToObj(i -> "m" + i).toList();
            server.server.createContext(
                    "/api/account",
                    exchange ->
                            json(
                                    exchange,
                                    Map.of(
                                            "permissions",
                                            List.of("sysQueuedMessageQuery", "sysQueuedMessageGet"),
                                            "edition",
                                            "community",
                                            "locale",
                                            "en")));
            server.server.createContext(
                    "/jmap/",
                    exchange -> {
                        var call =
                                JsonParser.parseString(
                                                new String(
                                                        exchange.getRequestBody().readAllBytes(),
                                                        StandardCharsets.UTF_8))
                                        .getAsJsonObject()
                                        .getAsJsonArray("methodCalls")
                                        .get(0)
                                        .getAsJsonArray();
                        String method = call.get(0).getAsString();
                        var args = call.get(1).getAsJsonObject();
                        Object data;
                        if (httpStatus.get() != 200) {
                            try (exchange) {
                                byte[] body = "private diagnostic".getBytes(StandardCharsets.UTF_8);
                                exchange.sendResponseHeaders(httpStatus.get(), body.length);
                                exchange.getResponseBody().write(body);
                            }
                            return;
                        }
                        if (deny.get()) {
                            method = "error";
                            data = Map.of("type", "forbidden");
                        } else if (method.endsWith("/query")) {
                            int first = args.get("position").getAsInt();
                            var matching =
                                    args.has("filter")
                                                    && args.getAsJsonObject("filter")
                                                            .get("to")
                                                            .getAsString()
                                                            .equals("missing")
                                            ? List.<String>of()
                                            : all;
                            var slice =
                                    matching.subList(
                                            first,
                                            Math.min(
                                                    first + args.get("limit").getAsInt(),
                                                    matching.size()));
                            data =
                                    Map.of(
                                            "accountId",
                                            "a",
                                            "queryState",
                                            "q",
                                            "position",
                                            first,
                                            "ids",
                                            slice);
                        } else {
                            var requested = args.getAsJsonArray("ids").asList();
                            fetched.add(requested.size());
                            data =
                                    Map.of(
                                            "accountId",
                                            "a",
                                            "state",
                                            "s",
                                            "notFound",
                                            List.of(),
                                            "list",
                                            requested.stream()
                                                    .map(id -> Map.of("id", id.getAsString()))
                                                    .toList());
                        }
                        json(
                                exchange,
                                Map.of(
                                        "sessionState",
                                        "s",
                                        "methodResponses",
                                        List.of(List.of(method, data, call.get(2).getAsString()))));
                    });
            new ServerProfiles(dir).save(server.profile());
            var stage = fx.call(Stage::new);
            Workspace workspace =
                    fx.call(
                            () -> {
                                var app =
                                        new Workspace(
                                                stage, new WorkspaceFiles(dir), Locale.ENGLISH);
                                stage.show();
                                ((PasswordField) stage.getScene().lookup("#profileKey"))
                                        .setText("fixtureKey");
                                ((Button) stage.getScene().lookup("#profileConnect")).fire();
                                return app;
                            });
            try {
                fx.await("authenticated", () -> workspace.sessions().current() != null);
                fx.run(() -> ((Button) stage.getScene().lookup("#openQueue")).fire());
                fx.await(
                        "first page",
                        () ->
                                stage.getScene().lookup("#queueMessages")
                                                instanceof TableView<?> table
                                        && table.getItems().size() == 25);
                assertEquals(List.of(25), fetched);
                fx.run(() -> ((Button) stage.getScene().lookup("#queueNext")).fire());
                fx.await(
                        "second page",
                        () ->
                                ((TableView<?>) stage.getScene().lookup("#queueMessages"))
                                                .getItems()
                                                .size()
                                        == 1);
                assertEquals(List.of(25, 1), fetched);
                fx.run(
                        () -> {
                            ((javafx.scene.control.TextField)
                                            stage.getScene().lookup("#queueFilter"))
                                    .setText("missing");
                            ((Button) stage.getScene().lookup("#queueSearch")).fire();
                        });
                fx.await(
                        "filtered empty",
                        () ->
                                ((Label) stage.getScene().lookup("#queueStatus"))
                                        .getText()
                                        .contains("No queued messages"));
                deny.set(true);
                fx.run(() -> ((Button) stage.getScene().lookup("#queueRefresh")).fire());
                fx.await(
                        "server denied",
                        () ->
                                ((Label) stage.getScene().lookup("#queueStatus"))
                                        .getText()
                                        .contains("Access denied"));
                httpStatus.set(403);
                fx.run(() -> ((Button) stage.getScene().lookup("#queueRefresh")).fire());
                fx.await(
                        "HTTP permission denied",
                        () ->
                                ((Label) stage.getScene().lookup("#queueStatus"))
                                        .getText()
                                        .contains("Access denied"));
                assertNotNull(workspace.sessions().current());
                httpStatus.set(503);
                fx.run(() -> ((Button) stage.getScene().lookup("#queueRefresh")).fire());
                fx.await(
                        "HTTP service unavailable",
                        () ->
                                ((Label) stage.getScene().lookup("#queueStatus"))
                                        .getText()
                                        .contains("Queue read failed"));
            } finally {
                fx.run(stage::hide);
            }
        }
    }
}
