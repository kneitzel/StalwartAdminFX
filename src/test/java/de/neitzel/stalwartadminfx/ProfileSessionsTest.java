package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;

/** Exercises OAuth rotation, revoked permissions and isolation of requests across server profiles. */
class ProfileSessionsTest {
    /** Creates the fixture for one session isolation test. */
    ProfileSessionsTest() {}

    /** Independent Stalwart HTTP fixture with identical account IDs on both origins. */
    static final class Server implements AutoCloseable {
        /** Loopback HTTP server for this fixture origin. */
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        /** Base URI advertised by this Stalwart fixture. */
        final URI origin = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        /** Signals that a delayed JMAP query reached the server. */
        final CountDownLatch queried = new CountDownLatch(1);
        /** Allows a previously suspended JMAP request to complete. */
        final CountDownLatch release = new CountDownLatch(1);
        /** Makes protected endpoints reject the test credential when set. */
        final AtomicBoolean revoked = new AtomicBoolean();
        /** Makes schema reads fail after a successful token exchange. */
        final AtomicBoolean schemaUnavailable = new AtomicBoolean();
        /** Refresh token returned by the next grant, or null to omit it. */
        volatile String issuedRefresh = "newRefresh";
        /** Access-token lifetime in seconds returned by the token endpoint. */
        volatile int lifetime = 100;
        /** Recorded form bodies submitted to the token endpoint. */
        final List<String> tokenRequests = new CopyOnWriteArrayList<>();

        /**
         * Starts a loopback Stalwart endpoint advertising the supplied permission.
         *
         * @param permission permission published by the fixture account
         * @throws Exception if the HTTP fixture or compressed schema cannot be initialized
         */
        Server(String permission) throws Exception {
            var bytes = new ByteArrayOutputStream();
            try (var zip = new GZIPOutputStream(bytes)) {
                zip.write("{\"objects\":{}}".getBytes(StandardCharsets.UTF_8));
            }
            byte[] zipped = bytes.toByteArray();
            String hash =
                    Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(MessageDigest.getInstance("SHA-256").digest(zipped));
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext(
                    "/",
                    e -> {
                        try (e) {
                            int status = 200;
                            String path = e.getRequestURI().getPath();
                            byte[] body;
                            if (path.equals("/auth/token")) {
                                tokenRequests.add(
                                        new String(
                                                e.getRequestBody().readAllBytes(),
                                                StandardCharsets.UTF_8));
                                var grant = new com.google.gson.JsonObject();
                                grant.addProperty("access_token", "fixtureKey");
                                grant.addProperty("token_type", "bearer");
                                grant.addProperty("scope", "urn:stalwart:oauth:scope:full");
                                grant.addProperty("expires_in", lifetime);
                                if (issuedRefresh != null)
                                    grant.addProperty("refresh_token", issuedRefresh);
                                body = grant.toString().getBytes(StandardCharsets.UTF_8);
                            } else if (revoked.get()
                                    || !"Bearer fixtureKey"
                                            .equals(
                                                    e.getRequestHeaders()
                                                            .getFirst("Authorization"))) {
                                status = 401;
                                body = new byte[0];
                            } else if (path.equals("/.well-known/jmap")) {
                                String text =
                                        """
                                        {"state":"s","username":"user","apiUrl":"%s/jmap/","downloadUrl":"d","uploadUrl":"u","eventSourceUrl":"e",
                                        "accounts":{"a":{"name":"User","isPersonal":true,"isReadOnly":false,"accountCapabilities":{"urn:stalwart:jmap":{}}}},
                                        "primaryAccounts":{"urn:stalwart:jmap":"a"},"capabilities":{"urn:ietf:params:jmap:core":{}}}
                                        """
                                                .formatted(origin);
                                body = text.getBytes(StandardCharsets.UTF_8);
                            } else if (path.equals("/api/account")) {
                                body =
                                        ("{\"permissions\":[\""
                                                        + permission
                                                        + "\"],\"edition\":\"community\",\"locale\":\"en\"}")
                                                .getBytes(StandardCharsets.UTF_8);
                            } else if (path.equals("/api/schema")) {
                                status = schemaUnavailable.get() ? 503 : 302;
                                e.getResponseHeaders().set("Location", "/api/schema/" + hash);
                                body = new byte[0];
                            } else if (path.equals("/api/schema/" + hash)) body = zipped;
                            else {
                                queried.countDown();
                                try {
                                    release.await(6, TimeUnit.SECONDS);
                                } catch (InterruptedException ex) {
                                    Thread.currentThread().interrupt();
                                }
                                body =
                                        "{\"methodResponses\":[],\"sessionState\":\"s\"}"
                                                .getBytes(StandardCharsets.UTF_8);
                            }
                            e.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
                            if (body.length > 0) e.getResponseBody().write(body);
                        }
                    });
            server.start();
        }

        /**
         * Constructs a desktop profile for this fixture origin.
         *
         * @return fixture server profile
         */
        ServerProfile profile() {
            return new ServerProfile(
                    UUID.randomUUID(), "Mail", "test", origin, ServerProfile.Method.API_KEY, "");
        }

        /** Releases any delayed request and stops the HTTP server. */
        @Override
        public void close() {
            release.countDown();
            server.stop(0);
        }
    }

    /**
     * Checks the PKCE verifier exchange and that only the rotated refresh token reaches the vault.
     *
     * @throws Exception if the HTTP fixture or the asynchronous credential flow fails
     */
    @Test
    void oauthCodeUsesOriginalVerifierAndOnlyRotatedRefreshTokenIsSaved() throws Exception {
        var secrets = new HashMap<String, String>();
        CredentialVault vault = vault(secrets);
        var authorization = new HashMap<String, String>();
        try (var server = new Server("sysDomainQuery");
                var manager =
                        new ProfileSessions(
                                vault,
                                uri -> {
                                    authorization.putAll(form(uri.getRawQuery()));
                                    try (var http = java.net.http.HttpClient.newHttpClient()) {
                                        var callback =
                                                URI.create(
                                                        authorization.get("redirect_uri")
                                                                + "?state="
                                                                + authorization.get("state")
                                                                + "&code=accepted");
                                        http.send(
                                                java.net.http.HttpRequest.newBuilder(callback)
                                                        .build(),
                                                java.net.http.HttpResponse.BodyHandlers
                                                        .discarding());
                                    }
                                },
                                () -> {})) {
            var profile =
                    new ServerProfile(
                            UUID.randomUUID(),
                            "Server",
                            "test",
                            server.origin,
                            ServerProfile.Method.OAUTH,
                            "registered");
            var first = manager.connect(profile, null, true).get(8, TimeUnit.SECONDS);
            assertTrue(first.allows("sysDomainQuery"));
            var post = form(server.tokenRequests.getFirst());
            assertEquals("authorization_code", post.get("grant_type"));
            assertEquals("registered", post.get("client_id"));
            assertEquals("accepted", post.get("code"));
            assertEquals(authorization.get("redirect_uri"), post.get("redirect_uri"));
            assertEquals(
                    authorization.get("code_challenge"),
                    Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(
                                                    post.get("code_verifier")
                                                            .getBytes(StandardCharsets.US_ASCII))));
            assertEquals(Map.of(profile.secretId(), "newRefresh"), secrets);
            manager.logout();
            assertTrue(manager.connect(profile, null, true).get(8, TimeUnit.SECONDS).remembered());
            assertEquals("refresh_token", form(server.tokenRequests.getLast()).get("grant_type"));
            assertEquals("newRefresh", form(server.tokenRequests.getLast()).get("refresh_token"));
        }
    }

    /**
     * Adapts an in-memory credential map to the vault interface.
     *
     * @param secrets in-memory credential store keyed by profile identity
     * @return map-backed test vault
     */
    static CredentialVault vault(Map<String, String> secrets) {
        return new CredentialVault() {
            /**
             * Retrieves the credential stored for one profile.
             *
             * @param id profile identity used as the vault key
             * @return stored credential or null if absent
             */
            public String read(String id) {
                return secrets.get(id);
            }

            /**
             * Replaces the credential associated with one profile.
             *
             * @param id profile identity used as the vault key
             * @param value credential to store
             */
            public void save(String id, String value) {
                secrets.put(id, value);
            }

            /**
             * Removes a profile's credential from the fixture vault.
             *
             * @param id profile identity used as the vault key
             */
            public void remove(String id) {
                secrets.remove(id);
            }
        };
    }

    /**
     * Retains a rotated credential when fetching the schema later fails.
     *
     * @throws Exception if the HTTP fixture or the asynchronous credential flow fails
     */
    @Test
    void rotatedCredentialSurvivesSubsequentSchemaOutage() throws Exception {
        var secrets = new ConcurrentHashMap<String, String>();
        try (var server = new Server("sysDomainQuery");
                var sessions =
                        new ProfileSessions(
                                vault(secrets),
                                uri -> fail("Unexpected browser launch"),
                                () -> {})) {
            var profile =
                    new ServerProfile(
                            UUID.randomUUID(),
                            "Mail",
                            "test",
                            server.origin,
                            ServerProfile.Method.OAUTH,
                            "desktop");
            secrets.put(profile.secretId(), "oldRefresh");
            server.schemaUnavailable.set(true);
            assertThrows(
                    ExecutionException.class,
                    () -> sessions.connect(profile, null, true).get(4, TimeUnit.SECONDS));
            assertNull(sessions.current());
            server.schemaUnavailable.set(false);
            assertTrue(
                    sessions.connect(profile, null, true)
                            .get(4, TimeUnit.SECONDS)
                            .allows("sysDomainQuery"));
            assertEquals(
                    List.of("oldRefresh", "newRefresh"),
                    server.tokenRequests.stream()
                            .map(post -> form(post).get("refresh_token"))
                            .toList());
        }
    }

    /**
     * Simulates browser approval through the authorization URL's registered loopback callback.
     *
     * @param authorization authorization URI produced by the browser flow
     * @throws Exception if the authorization callback cannot be delivered
     */
    static void approve(URI authorization) throws Exception {
        var query = form(authorization.getRawQuery());
        try (var client = java.net.http.HttpClient.newHttpClient()) {
            var callback =
                    URI.create(
                            query.get("redirect_uri")
                                    + "?state="
                                    + query.get("state")
                                    + "&code=approved");
            client.send(
                    java.net.http.HttpRequest.newBuilder(callback).build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding());
        }
    }

    /**
     * Decodes a URL-encoded OAuth form.
     *
     * @param encoded URL-encoded form data
     * @return decoded field names and values
     */
    private static Map<String, String> form(String encoded) {
        var values = new HashMap<String, String>();
        for (var entry : encoded.split("&")) {
            var pair = entry.split("=", 2);
            values.put(pair[0], URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
        }
        return values;
    }

    /**
     * Blocks a delayed request from populating a session after a switch to an identically named account.
     *
     * @throws Exception if the HTTP fixture or the asynchronous credential flow fails
     */
    @Test
    void staleRequestsCannotPopulateAnIdenticalAccountAfterSwitch() throws Exception {
        try (var a = new Server("sysDomainQuery");
                var b = new Server("sysQueuedMessageQuery");
                var manager =
                        new ProfileSessions(CredentialVault.memoryOnly(), uri -> {}, () -> {})) {
            var first = manager.connect(a.profile(), "fixtureKey", false).get(5, TimeUnit.SECONDS);
            var pending =
                    manager.read(
                            first,
                            ctx ->
                                    ctx.client()
                                            .callAccount(
                                                    ctx.session(),
                                                    ctx.accountId(),
                                                    "urn:stalwart:jmap",
                                                    "x:Domain/query",
                                                    Map.of()));
            assertTrue(a.queried.await(3, TimeUnit.SECONDS));
            var second = manager.connect(b.profile(), "fixtureKey", true).get(5, TimeUnit.SECONDS);
            a.release.countDown();
            assertThrows(RuntimeException.class, pending::join);
            assertSame(second, manager.current());
            assertTrue(second.allows("sysQueuedMessageQuery"));
            assertFalse(second.allows("sysDomainQuery"));
            assertFalse(second.remembered());
            b.revoked.set(true);
            var expired =
                    manager.read(
                            second,
                            ctx ->
                                    ctx.client()
                                            .callAccount(
                                                    ctx.session(),
                                                    ctx.accountId(),
                                                    "urn:stalwart:jmap",
                                                    "x:QueuedMessage/query",
                                                    Map.of()));
            assertThrows(RuntimeException.class, expired::join);
            assertNull(manager.current());
        }
    }
}
