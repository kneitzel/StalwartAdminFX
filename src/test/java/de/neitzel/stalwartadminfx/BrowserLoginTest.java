package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Exercises PKCE and state handling on the browser login's temporary loopback listener. */
class BrowserLoginTest {
    /** Creates the fixture for one browser callback test. */
    BrowserLoginTest() {}

    /**
     * Checks the S256 challenge, rejects a mismatched state and accepts the approved code only once.
     *
     * @throws Exception if the loopback exchange, digest calculation or timed wait fails
     */
    @Test
    void publicClientAcceptsExactlyOneMatchingLoopbackResponse() throws Exception {
        try (var login =
                        new BrowserLogin(
                                URI.create("https://mail.example"),
                                "public id",
                                Duration.ofSeconds(30));
                var web = HttpClient.newHttpClient()) {
            URI url = login.authorizationUri();
            assertEquals("https://mail.example/login", url.toString().split("\\?")[0]);
            Map<String, String> q = new HashMap<>();
            for (String pair : url.getRawQuery().split("&")) {
                var kv = pair.split("=", 2);
                q.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
            }
            assertEquals("public id", q.get("client_id"));
            assertEquals("S256", q.get("code_challenge_method"));
            assertTrue(q.get("scope").contains("urn:stalwart:oauth:scope:full"));
            URI callback = URI.create(q.get("redirect_uri"));
            assertEquals("127.0.0.1", callback.getHost());
            assertTrue(callback.getPort() > 0);
            assertEquals(400, send(web, callback + "?state=wrong&code=other"));
            assertFalse(login.result().isDone());
            assertEquals(200, send(web, callback + "?state=" + q.get("state") + "&code=approved"));
            var accepted = login.result().get(2, TimeUnit.SECONDS);
            assertEquals("approved", accepted.code());
            assertEquals(callback, accepted.redirectUri());
            assertEquals(
                    q.get("code_challenge"),
                    Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(
                                                    accepted.verifier()
                                                            .getBytes(StandardCharsets.US_ASCII))));
            assertEquals(409, send(web, callback + "?state=" + q.get("state") + "&code=replay"));
        }
    }

    /**
     * Sends a simulated browser callback and discards its body.
     *
     * @param web HTTP client acting as the browser
     * @param target full callback URI including its query string
     * @return HTTP status returned by the callback listener
     * @throws Exception if the callback request fails or the calling thread is interrupted
     */
    private int send(HttpClient web, String target) throws Exception {
        return web.send(
                        HttpRequest.newBuilder(URI.create(target)).GET().build(),
                        HttpResponse.BodyHandlers.discarding())
                .statusCode();
    }
}
