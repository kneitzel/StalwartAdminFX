package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.sun.net.httpserver.HttpExchange;

import de.neitzel.fx.test.*;
import de.neitzel.fx.view.DataGrid;

import javafx.scene.control.*;
import javafx.stage.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Exercises the UI and qualified 1.2.1 writer against a private, mutable in-process registry. */
@FxTest
@EnabledIfEnvironmentVariable(named = "STALWART_SCHEMA_121", matches = ".+")
class ControlledDeletionWireIT {
    /** Creates the fixture for one deletion preview test. */
    ControlledDeletionWireIT() {}

    /**
     * Exercises the deletion preview against a fixture that records owner edits and the final domain
     * deletion.
     *
     * @param fx fixture for running or observing work on the JavaFX application thread
     * @param path isolated directory for the test workspace and its files
     * @throws Exception if the fixture or its FX-thread operation fails
     */
    @Test
    void opensPreviewEditsOnlyExplicitOwnerFieldsAndDestroysDomainLast(
            FxFixture fx, @TempDir Path path) throws Exception {
        byte[] schema = Files.readAllBytes(Path.of(System.getenv("STALWART_SCHEMA_121")));
        String hash =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(MessageDigest.getInstance("SHA-256").digest(schema));
        Map<String, JsonObject> records = new LinkedHashMap<>();
        for (String json :
                List.of(
                        "{'id':'d','name':'remove.test','enable':true,'aliases':{}}",
                        "{'id':'else','name':'keep.test','enable':true,'aliases':{}}",
                        "{'id':'u','@type':'User','name':'user','domainId':'else','memberGroupIds':{'g':true,'keep':true},'aliases':{'4':{'name':'extra','enable':false,'domainId':'d'},'66':{'name':'another','enable':true,'domainId':'else'}}}",
                        "{'id':'g','@type':'Group','name':'target-group','domainId':'d','aliases':{}}",
                        "{'id':'keep','@type':'Group','name':'other-group','domainId':'else','aliases':{}}",
                        "{'id':'singleton','defaultDomainId':'else'}")) {
            var item = JsonParser.parseString(json.replace('\'', '"')).getAsJsonObject();
            records.put(item.get("id").getAsString(), item);
        }
        var writes = new CopyOnWriteArrayList<String>();
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery")) {
            server.server.createContext(
                    "/api/account",
                    e ->
                            json(
                                    e,
                                    Map.of(
                                            "locale",
                                            "en",
                                            "edition",
                                            "community",
                                            "permissions",
                                            List.of(
                                                    "sysDomainQuery",
                                                    "sysDomainGet",
                                                    "sysDomainDestroy",
                                                    "sysAccountQuery",
                                                    "sysAccountGet",
                                                    "sysAccountUpdate",
                                                    "sysAccountDestroy",
                                                    "sysMailingListQuery",
                                                    "sysMailingListGet",
                                                    "sysDkimSignatureQuery",
                                                    "sysDkimSignatureGet",
                                                    "sysSystemSettingsGet"))));
            server.server.createContext(
                    "/api/schema",
                    e -> {
                        try (e) {
                            e.getResponseHeaders().set("Location", "/api/schema/" + hash);
                            e.sendResponseHeaders(302, -1);
                        }
                    });
            server.server.createContext(
                    "/api/schema/" + hash,
                    e -> {
                        try (e) {
                            e.sendResponseHeaders(200, schema.length);
                            e.getResponseBody().write(schema);
                        }
                    });
            server.server.createContext(
                    "/jmap/",
                    e -> {
                        synchronized (records) {
                            var request =
                                    JsonParser.parseString(
                                                    new String(
                                                            e.getRequestBody().readAllBytes(),
                                                            StandardCharsets.UTF_8))
                                            .getAsJsonObject();
                            var call =
                                    request.getAsJsonArray("methodCalls").get(0).getAsJsonArray();
                            String method = call.get(0).getAsString();
                            var args = call.get(1).getAsJsonObject();
                            var data = new LinkedHashMap<String, Object>();
                            data.put("accountId", "a");
                            List<String> candidates =
                                    switch (method.split("/")[0]) {
                                        case "x:Domain" -> List.of("d", "else");
                                        case "x:Account" -> List.of("u", "g", "keep");
                                        case "x:SystemSettings" -> List.of("singleton");
                                        default -> List.of();
                                    };
                            if (method.endsWith("/query")) {
                                var ids =
                                        candidates.stream()
                                                .filter(records::containsKey)
                                                .skip(args.get("position").getAsInt())
                                                .toList();
                                data.put("ids", ids);
                                data.put("position", args.get("position"));
                                data.put(
                                        "total",
                                        candidates.stream().filter(records::containsKey).count());
                            } else if (method.endsWith("/get")) {
                                var ids =
                                        args.getAsJsonArray("ids").asList().stream()
                                                .map(JsonElement::getAsString)
                                                .toList();
                                data.put(
                                        "list",
                                        ids.stream()
                                                .map(records::get)
                                                .filter(Objects::nonNull)
                                                .toList());
                                data.put(
                                        "notFound",
                                        ids.stream()
                                                .filter(id -> !records.containsKey(id))
                                                .toList());
                            } else if (args.has("update")) {
                                var patches = args.getAsJsonObject("update").getAsJsonObject("u");
                                String key = patches.keySet().iterator().next();
                                writes.add(key);
                                if (patches.get(key).isJsonNull()
                                        && Set.of("aliases/4", "memberGroupIds/g").contains(key))
                                    records.get("u")
                                            .getAsJsonObject(key.split("/")[0])
                                            .remove(key.split("/")[1]);
                                data.put("updated", Collections.singletonMap("u", null));
                            } else {
                                String id = args.getAsJsonArray("destroy").get(0).getAsString();
                                writes.add(method + " " + id);
                                records.remove(id);
                                data.put("destroyed", List.of(id));
                            }
                            json(
                                    e,
                                    Map.of(
                                            "sessionState",
                                            "s",
                                            "methodResponses",
                                            List.of(List.of(method, data, call.get(2)))));
                        }
                    });
            new ServerProfiles(path).save(server.profile());
            Stage stage = fx.call(Stage::new);
            Workspace workspace =
                    fx.call(
                            () -> {
                                var w =
                                        new Workspace(
                                                stage, new WorkspaceFiles(path), Locale.ENGLISH);
                                stage.show();
                                return w;
                            });
            try {
                fx.run(
                        () -> {
                            ((PasswordField) stage.getScene().lookup("#profileKey"))
                                    .setText("fixtureKey");
                            button(stage, "profileConnect").fire();
                        });
                fx.await("connected", () -> !button(stage, "openDirectory").isDisabled());
                fx.run(() -> button(stage, "openDirectory").fire());
                fx.await(
                        "directory loaded",
                        () ->
                                stage.getScene().lookup("#directoryProgress") instanceof Label label
                                        && label.getText().contains("Loaded"));
                @SuppressWarnings("unchecked")
                var grid =
                        fx.call(
                                () ->
                                        (DataGrid<String, DirectoryIndex.Row>)
                                                stage.getScene().lookup("#directoryGrid"));
                fx.await(
                        "domain in grid",
                        () ->
                                grid.stateProperty().get().result() != null
                                        && grid.stateProperty().get().result().rows().stream()
                                                .anyMatch(row -> row.key().equals("d:d")));
                fx.run(
                        () -> {
                            grid.select("d:d");
                            button(stage, "directoryOpen").fire();
                        });
                fx.await(
                        "editable domain",
                        () ->
                                stage.getScene().lookup("#directoryTitle") instanceof Label label
                                        && label.getText().equals("remove.test"));
                fx.run(
                        () -> {
                            var details = stage.getScene().lookup("#directoryTitle").getParent();
                            ((Button) details.lookup("#directoryDeletion")).fire();
                        });
                fx.await(
                        "preview window",
                        () ->
                                Window.getWindows().stream()
                                        .anyMatch(
                                                w ->
                                                        w.getScene() != null
                                                                && w.getScene()
                                                                                .lookup(
                                                                                        "#deletionStart")
                                                                        != null));
                Stage preview =
                        fx.call(
                                () ->
                                        (Stage)
                                                Window.getWindows().stream()
                                                        .filter(
                                                                w ->
                                                                        w.getScene() != null
                                                                                && w.getScene()
                                                                                                .lookup(
                                                                                                        "#deletionStart")
                                                                                        != null)
                                                        .findFirst()
                                                        .orElseThrow());
                fx.await("read preview", () -> !button(preview, "deletionAll").isDisabled());
                assertTrue(writes.isEmpty());
                fx.run(
                        () -> {
                            button(preview, "deletionAll").fire();
                            button(preview, "deletionStart").fire();
                            button(preview, "deletionStart").fire();
                        });
                fx.await(
                        "confirmed run",
                        () ->
                                ((Label) preview.getScene().lookup("#deletionReport"))
                                        .getText()
                                        .contains("Pass finished"));
                assertEquals(
                        List.of(
                                "aliases/4",
                                "memberGroupIds/g",
                                "x:Account/set g",
                                "x:Domain/set d"),
                        writes);
                synchronized (records) {
                    assertEquals(
                            Set.of("66"), records.get("u").getAsJsonObject("aliases").keySet());
                    assertEquals(
                            Set.of("keep"),
                            records.get("u").getAsJsonObject("memberGroupIds").keySet());
                    assertTrue(records.containsKey("else"));
                    assertFalse(records.containsKey("d"));
                }
                fx.run(preview::close);
            } finally {
                fx.run(
                        () -> {
                            stage.close();
                        });
            }
        }
    }

    /**
     * Looks up a named control on the test stage.
     *
     * @param stage stage displaying the workbench
     * @param id CSS ID of the requested control
     * @return button with the requested CSS ID
     */
    private static Button button(Stage stage, String id) {
        return (Button) stage.getScene().lookup("#" + id);
    }

    /**
     * Sends a JSON response to the desktop's request.
     *
     * @param ex incoming HTTP exchange
     * @param value response object to serialize as JSON
     * @throws java.io.IOException if the HTTP response cannot be written
     */
    private static void json(HttpExchange ex, Object value) throws java.io.IOException {
        byte[] bytes =
                new GsonBuilder()
                        .serializeNulls()
                        .create()
                        .toJson(value)
                        .getBytes(StandardCharsets.UTF_8);
        try (ex) {
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
        }
    }
}
