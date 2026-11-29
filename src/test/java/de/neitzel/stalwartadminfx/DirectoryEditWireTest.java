package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.sun.net.httpserver.HttpExchange;

import de.neitzel.net.jmap.stalwart.management.RegistryWriter.Kind;
import de.neitzel.stalwartadminfx.DirectoryPlan.*;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Exercises qualified production writer, preflight and readback against a recording JMAP endpoint.
 */
class DirectoryEditWireTest {
    /** Creates the fixture for one registry edit test. */
    DirectoryEditWireTest() {}

    /**
     * Verifies that partial refusal preserves the literal list recipients and memberships outside the
     * edit.
     *
     * @throws Exception if the loopback registry or directory operation fails
     */
    @Test
    void preservesLiteralListRecipientsAndUnrelatedMembershipsThroughPartialRefusal()
            throws Exception {
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery");
                var sessions =
                        new ProfileSessions(
                                ProfileSessionsTest.vault(new HashMap<>()), u -> {}, () -> {})) {
            installSchema(server);
            server.server.createContext(
                    "/api/account",
                    e ->
                            respond(
                                    e,
                                    Map.of(
                                            "edition",
                                            "community",
                                            "locale",
                                            "en",
                                            "permissions",
                                            List.of(
                                                    "sysAccountGet",
                                                    "sysAccountUpdate",
                                                    "sysMailingListGet",
                                                    "sysMailingListUpdate",
                                                    "sysDomainQuery"))));
            var accounts = new LinkedHashMap<String, Boolean>(Map.of("otherGroup", true));
            var recipients =
                    new LinkedHashMap<String, Boolean>(Map.of("Legacy.SPELLING@Example.COM", true));
            var sets = new CopyOnWriteArrayList<String>();
            server.server.createContext(
                    "/jmap/",
                    e -> {
                        var c =
                                JsonParser.parseString(
                                                new String(
                                                        e.getRequestBody().readAllBytes(),
                                                        StandardCharsets.UTF_8))
                                        .getAsJsonObject()
                                        .getAsJsonArray("methodCalls")
                                        .get(0)
                                        .getAsJsonArray();
                        String name = c.get(0).getAsString();
                        var args = c.get(1).getAsJsonObject();
                        Object body;
                        if (name.endsWith("/get")) {
                            boolean list = name.startsWith("x:MailingList");
                            String id = list ? "list" : "user";
                            Map<String, Object> row = new LinkedHashMap<>();
                            row.put("id", id);
                            if (list) {
                                row.put("name", "Original");
                                row.put("recipients", recipients);
                            } else {
                                row.put("@type", "User");
                                row.put("memberGroupIds", accounts);
                            }
                            body =
                                    Map.of(
                                            "accountId",
                                            "a",
                                            "state",
                                            "S",
                                            "list",
                                            List.of(row),
                                            "notFound",
                                            List.of());
                        } else {
                            var patch = args.getAsJsonObject("update");
                            var id = patch.keySet().iterator().next();
                            var fields = patch.getAsJsonObject(id);
                            sets.add(id + "=" + fields);
                            if (fields.has("name"))
                                body =
                                        Map.of(
                                                "accountId",
                                                "a",
                                                "notUpdated",
                                                Map.of(id, Map.of("type", "invalidProperties")));
                            else {
                                if (id.equals("user")) accounts.put("newGroup", true);
                                else recipients.put("New/Case~@Example.org", true);
                                body = Map.of("accountId", "a", "updated", Map.of(id, Map.of()));
                            }
                        }
                        respond(
                                e,
                                Map.of(
                                        "sessionState",
                                        "s",
                                        "methodResponses",
                                        List.of(List.of(name, body, c.get(2).getAsString()))));
                    });
            var owner = sessions.connect(server.profile(), "fixtureKey", false).join();
            var api = new DirectoryEditGateway(sessions, owner, () -> true);
            var plan = new DirectoryPlan();
            var list = new Target(Kind.MAILING_LIST, "list", "", "List owner");
            var user = new Target(Kind.ACCOUNT, "user", "User", "Member owner");
            plan.stage(new Change(list, Field.RECIPIENT, "New/Case~@Example.org", false, true));
            plan.stage(new Change(user, Field.MEMBERSHIP, "newGroup", false, true));
            plan.stage(new Change(list, Field.NAME, "", "Original", "Desired"));
            plan.apply(api);
            assertEquals(
                    List.of(Status.VERIFIED, Status.VERIFIED, Status.REJECTED),
                    plan.lines().stream().map(Line::status).toList());
            assertEquals("Desired", plan.lines().getLast().change().after());
            assertEquals("invalidProperties", plan.lines().getLast().error());
            assertEquals(
                    List.of(
                            "list={'recipients/New~1Case~0@Example.org':true}",
                            "user={'memberGroupIds/newGroup':true}",
                            "list={'name':'Desired'}"),
                    sets.stream().map(text -> text.replace((char) 34, (char) 39)).toList());
            assertEquals(
                    Set.of("Legacy.SPELLING@Example.COM", "New/Case~@Example.org"),
                    recipients.keySet());
            assertEquals(Set.of("otherGroup", "newGroup"), accounts.keySet());
        }
    }

    /**
     * Installs the registry schema served by the loopback edit fixture.
     *
     * @param server loopback Stalwart server serving the schema
     * @throws Exception if the schema fixture cannot be loaded or encoded
     */
    static void installSchema(ProfileSessionsTest.Server server) throws Exception {
        var bytes =
                Objects.requireNonNull(
                                DirectoryEditWireTest.class.getResourceAsStream(
                                        "/stalwart-1.2.1/schema_oss.json.gz"))
                        .readAllBytes();
        String hash =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        server.server.createContext(
                "/api/schema",
                e -> {
                    try (e) {
                        if (e.getRequestURI().getPath().equals("/api/schema")) {
                            e.getResponseHeaders().add("Location", "/api/schema/" + hash);
                            e.sendResponseHeaders(302, -1);
                        } else {
                            e.sendResponseHeaders(200, bytes.length);
                            e.getResponseBody().write(bytes);
                        }
                    }
                });
    }

    /**
     * Serializes the fixture's registry response to the HTTP exchange.
     *
     * @param e incoming HTTP exchange
     * @param result registry result to serialize
     * @throws IOException if the HTTP response cannot be written
     */
    static void respond(HttpExchange e, Object result) throws IOException {
        try (e) {
            var bytes =
                    new GsonBuilder()
                            .serializeNulls()
                            .create()
                            .toJson(result)
                            .getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, bytes.length);
            e.getResponseBody().write(bytes);
        }
    }
}
