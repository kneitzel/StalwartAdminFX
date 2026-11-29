package de.neitzel.stalwartadminfx;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * One pending native Stalwart authorization using an ephemeral IPv4 loopback listener and S256
 * PKCE.
 */
final class BrowserLogin implements AutoCloseable {
    /**
     * An accepted authorization callback. Diagnostics omit the code and verifier.
     *
     * @param code authorization code consumed by the token endpoint
     * @param verifier original proof-key verifier
     * @param redirectUri callback URI bound to this request
     */
    record Grant(String code, String verifier, URI redirectUri) {
        /**
         * Supplies a diagnostic label suitable for logs.
         * @return a constant description that omits the authorization code and verifier
         */
        @Override
        public String toString() {
            return "OAuth callback";
        }
    }

    /** Entropy source for independent state and PKCE tokens. */
    private static final SecureRandom RANDOM = new SecureRandom();
    /** Nonce that binds the redirect to this browser login. */
    private final String state = randomToken();
    /** PKCE secret presented when exchanging the authorization code. */
    private final String verifier = randomToken();
    /** Completes with the callback grant or a login failure. */
    private final CompletableFuture<Grant> result = new CompletableFuture<>();
    /** Loopback endpoint receiving this login's redirect. */
    private final HttpServer listener;
    /** Registered redirect URI including the allocated listener port. */
    private final URI callback;
    /** Browser destination carrying the state and code challenge. */
    private final URI authorizationUri;

    /**
     * Binds an ephemeral port on numeric loopback and constructs the public-client authorization
     * URL.
     *
     * @param origin trusted Stalwart origin
     * @param clientId public OAuth registration for this desktop application
     * @param timeout maximum time for interactive authorization
     * @throws IOException if the callback listener cannot start
     */
    BrowserLogin(URI origin, String clientId, Duration timeout) throws IOException {
        listener = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 8);
        callback = URI.create("http://127.0.0.1:" + listener.getAddress().getPort() + "/callback");
        String challenge;
        try {
            challenge =
                    encodeBytes(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        authorizationUri =
                origin.resolve(
                        "/login?response_type=code&client_id="
                                + encode(clientId)
                                + "&redirect_uri="
                                + encode(callback.toString())
                                + "&scope="
                                + encode("urn:stalwart:oauth:scope:full")
                                + "&state="
                                + state
                                + "&code_challenge_method=S256&code_challenge="
                                + challenge);
        listener.createContext("/callback", this::handle);
        listener.start();
        result.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Obtains the authorization request for the default system browser.
     *
     * @return Stalwart login URL with PKCE S256, state, full scope and callback URI
     */
    URI authorizationUri() {
        return authorizationUri;
    }

    /**
     * Awaits the single matching callback, rejection, timeout or cancellation.
     *
     * @return future carrying the validated grant
     */
    CompletableFuture<Grant> result() {
        return result;
    }

    /**
     * Validates the callback and sends a credential-free confirmation to the browser.
     *
     * @param exchange inbound loopback HTTP request
     * @throws IOException if the response cannot be sent
     */
    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            int status = 400;
            byte[] body = "Invalid callback.".getBytes(StandardCharsets.US_ASCII);
            if ("GET".equals(exchange.getRequestMethod())
                    && callback.getPath().equals(exchange.getRequestURI().getRawPath())) {
                Map<String, String> query = query(exchange.getRequestURI().getRawQuery());
                if (state.equals(query.get("state"))) {
                    String code = query.get("code");
                    boolean accepted = false;
                    if (code != null && !code.isBlank() && !query.containsKey("error")) {
                        accepted = result.complete(new Grant(code, verifier, callback));
                    } else if (code == null && query.containsKey("error")) {
                        accepted =
                                result.completeExceptionally(
                                        new IOException("Authorization declined"));
                    }
                    if (accepted) {
                        status = 200;
                        body =
                                "You can return to StalwartAdminFX."
                                        .getBytes(StandardCharsets.US_ASCII);
                    } else if (result.isDone()) status = 409;
                }
            }
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=us-ascii");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    /**
     * Decodes a bounded query and rejects duplicate or malformed parameters.
     *
     * @param raw raw callback query without the question mark
     * @return decoded parameters, or an empty map when invalid
     */
    private static Map<String, String> query(String raw) {
        Map<String, String> result = new HashMap<>();
        if (raw == null || raw.length() > 8192) return Map.of();
        try {
            for (String pair : raw.split("&")) {
                String[] parts = pair.split("=", 2);
                if (parts.length != 2
                        || result.put(
                                        URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                                        URLDecoder.decode(parts[1], StandardCharsets.UTF_8))
                                != null) return Map.of();
            }
        } catch (IllegalArgumentException malformed) {
            return Map.of();
        }
        return result;
    }

    /**
     * Generates a fresh nonce or verifier from the operating system random source.
     *
     * @return 256 random bits encoded with unpadded base64url
     */
    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return encodeBytes(bytes);
    }

    /**
     * Encodes PKCE digest or random data for URL parameters.
     *
     * @param bytes source octets
     * @return unpadded base64url text
     */
    private static String encodeBytes(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Encodes a parameter value for an authorization request.
     *
     * @param value unescaped value
     * @return UTF-8 form-encoded parameter
     */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Cancels an unused callback and releases the listening port. */
    @Override
    public void close() {
        result.cancel(false);
        listener.stop(0);
    }
}
