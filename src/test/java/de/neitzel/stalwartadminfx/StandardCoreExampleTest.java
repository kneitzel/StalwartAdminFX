package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import de.neitzel.net.jmap.*;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Runs the consumer example against a server implementing only Standard JMAP Core. */
class StandardCoreExampleTest {
    /** Creates the fixture for one standard JMAP discovery test. */
    StandardCoreExampleTest() {}

    /**
     * Exercises discovery and Core/echo against a server with no vendor-specific account capability.
     *
     * @throws Exception if the loopback HTTP server or the JMAP request fails
     */
    @Test
    void discoversCoreAndEchoesAValueWithoutAVendorAccount() throws Exception {
        var endpoint = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var origin = URI.create("http://127.0.0.1:" + endpoint.getAddress().getPort());
        endpoint.createContext(
                "/.well-known/jmap",
                exchange ->
                        reply(
                                exchange,
                                200,
                                """
                                {"username":"reader","state":"S","capabilities":{"urn:ietf:params:jmap:core":{
                                  "maxSizeUpload":5242880,"maxConcurrentUpload":4,"maxSizeRequest":1048576,
                                  "maxConcurrentRequests":4,"maxCallsInRequest":16,"maxObjectsInGet":256,
                                  "maxObjectsInSet":128,"collationAlgorithms":["i;ascii-casemap"]}},
                                 "accounts":{},"primaryAccounts":{},"apiUrl":"%1$s/api","uploadUrl":"%1$s/upload/{accountId}",
                                 "downloadUrl":"%1$s/download/{accountId}/{blobId}/{name}","eventSourceUrl":"%1$s/events?types={types}&closeafter={closeafter}&ping={ping}"}
                                """
                                        .formatted(origin)));
        endpoint.createContext(
                "/api",
                exchange -> {
                    var request =
                            JsonParser.parseString(
                                            new String(
                                                    exchange.getRequestBody().readAllBytes(),
                                                    StandardCharsets.UTF_8))
                                    .getAsJsonObject();
                    var using = request.getAsJsonArray("using");
                    var calls = request.getAsJsonArray("methodCalls");
                    if (using.size() != 1
                            || !JmapSession.CORE.equals(using.get(0).getAsString())
                            || calls.size() != 1
                            || !"Core/echo"
                                    .equals(calls.get(0).getAsJsonArray().get(0).getAsString())) {
                        reply(exchange, 400, "{}");
                        return;
                    }
                    reply(
                            exchange,
                            200,
                            "{\"methodResponses\":" + calls + ",\"sessionState\":\"S\"}");
                });
        endpoint.start();
        try (var client = new JmapClient(origin, Duration.ofSeconds(3), Map.of())) {
            var session = client.discover().get(5, TimeUnit.SECONDS);
            assertEquals(java.util.Set.of(JmapSession.CORE), session.capabilities().keySet());
            var call =
                    new JmapInvocation("Core/echo", Map.of("message", "read-workbench"), "sample");
            var response =
                    client.execute(session, new JmapRequest(List.of(), List.of(call), null))
                            .get(5, TimeUnit.SECONDS);
            var echoed = response.methodResponses().getFirst();
            assertEquals("sample", echoed.callId());
            assertEquals("read-workbench", echoed.arguments().get("message"));
        } finally {
            endpoint.stop(0);
        }
    }

    /**
     * Sends a fixture response with the requested HTTP status.
     *
     * @param exchange incoming HTTP exchange
     * @param status HTTP response status
     * @param response response body to send to the client
     * @throws IOException if the HTTP response cannot be written
     */
    private static void reply(HttpExchange exchange, int status, String response)
            throws IOException {
        try (exchange) {
            var bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
