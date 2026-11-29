package de.neitzel.stalwartadminfx;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Non-secret server connection settings with a stable profile identifier.
 *
 * @param id opaque persistent profile ID
 * @param name operator-visible profile name
 * @param environment deployment label
 * @param origin trusted server origin
 * @param method configured authentication mechanism
 * @param clientId public OAuth client registration, empty for API keys
 */
record ServerProfile(
        UUID id, String name, String environment, URI origin, Method method, String clientId) {
    /** Authentication choices supported by the desktop. */
    enum Method {
        /** Explicitly scoped Stalwart bearer API credential. */
        API_KEY,
        /** Authorization-code flow for a registered public client. */
        OAUTH
    }

    /**
     * Validates identity, trusted transport and the selected authentication settings.
     *
     * @param id opaque persistent profile ID
     * @param name profile name
     * @param environment environment label
     * @param origin HTTPS or numeric loopback HTTP origin
     * @param method authentication selection
     * @param clientId public OAuth client ID for browser authorization
     * @throws IllegalArgumentException for invalid profile data
     * @throws NullPointerException when a required field is null
     */
    ServerProfile {
        Objects.requireNonNull(id);
        Objects.requireNonNull(method);
        name = name.strip();
        environment = environment.strip();
        clientId = clientId.strip();
        if (name.isEmpty() || method == Method.OAUTH && clientId.isEmpty())
            throw new IllegalArgumentException("Incomplete profile");
        String host = origin.getHost();
        boolean local = "127.0.0.1".equals(host) || "[::1]".equals(host);
        if (host == null
                || origin.getRawUserInfo() != null
                || origin.getRawQuery() != null
                || origin.getRawFragment() != null
                || !(origin.getRawPath().isEmpty() || origin.getRawPath().equals("/"))
                || origin.getPort() > 65535
                || !("https".equalsIgnoreCase(origin.getScheme())
                        || local && "http".equalsIgnoreCase(origin.getScheme()))) {
            throw new IllegalArgumentException("Invalid profile origin");
        }
        if (method == Method.API_KEY) clientId = "";
    }

    /**
     * Partitions OS credentials by profile, endpoint, authentication method and registration.
     *
     * @return stable non-secret credential namespace
     */
    String secretId() {
        return id
                + "-"
                + UUID.nameUUIDFromBytes(
                        (origin + "|" + method + "|" + clientId).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public String toString() {
        return environment.isEmpty() ? name : name + " · " + environment;
    }
}
