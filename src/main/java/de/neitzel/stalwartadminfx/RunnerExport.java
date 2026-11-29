package de.neitzel.stalwartadminfx;

import com.google.gson.Gson;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.function.Function;

/**
 * Writes Prometheus textfile gauges and delivers durable notifications over an independent HTTP
 * channel.
 */
final class RunnerExport implements AutoCloseable {
    /** Validated export configuration. */
    private final RunnerConfig config;

    /** Optional collector textfile resolved against the workspace. */
    private final Path metrics;

    /** Latest published public gauges; heartbeats and measurements invalidate this value. */
    private String published;

    /** Process-owned credential resolver. */
    private final Function<String, String> secrets;

    /** Transport with automatic redirects disabled. */
    private final HttpClient http =
            HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(3))
                    .build();

    /**
     * Prepares a receiver without resolving any credentials or contacting the destination.
     *
     * @param workspace base directory for relative textfile paths
     * @param config validated scheduling and export settings
     * @param secrets runtime environment lookup
     */
    RunnerExport(Path workspace, RunnerConfig config, Function<String, String> secrets) {
        this.config = config;
        this.secrets = secrets;
        metrics =
                config.prometheusFile() == null ? null : workspace.resolve(config.prometheusFile());
    }

    /**
     * Publishes heartbeat, staleness threshold, pending notifications, and each profile’s outcome, consecutive failures, alarm and maintenance state.
     *
     * @param s committed scheduler state
     * @throws IOException if the metrics file cannot be replaced
     */
    void metrics(RunnerLedger s) throws IOException {
        if (metrics == null) return;
        String label = "point=\"" + s.point + "\"";
        var out =
                new StringBuilder(
                        "stalwart_admin_runner_heartbeat_seconds{"
                                + label
                                + "} "
                                + s.heartbeat / 1000
                                + "\n");
        out.append("stalwart_admin_runner_stale_after_seconds{")
                .append(label)
                .append("} ")
                .append(config.staleSeconds())
                .append('\n');
        long pending =
                config.webhookUrlEnvironment() == null
                        ? 0
                        : s.events.stream().filter(event -> !event.exported).count();
        out.append("stalwart_admin_runner_pending_notifications{")
                .append(label)
                .append("} ")
                .append(pending)
                .append('\n');
        s.slots.forEach(
                (id, slot) -> {
                    var labels = "{" + label + ",profile=\"" + id + "\"}";
                    out.append("stalwart_admin_profile_alarm")
                            .append(labels)
                            .append(' ')
                            .append(slot.alarm ? 1 : 0)
                            .append('\n');
                    out.append("stalwart_admin_profile_maintenance")
                            .append(labels)
                            .append(' ')
                            .append(slot.maintenance ? 1 : 0)
                            .append('\n');
                    out.append("stalwart_admin_profile_consecutive_failures")
                            .append(labels)
                            .append(' ')
                            .append(slot.failures)
                            .append('\n');
                    out.append("stalwart_admin_profile_result{")
                            .append(label)
                            .append(",profile=\"")
                            .append(id)
                            .append("\",status=\"")
                            .append(slot.result)
                            .append("\"} 1\n");
                });
        String snapshot = out.toString();
        if (!snapshot.equals(published)) {
            RunnerLedger.publish(metrics, snapshot, true);
            published = snapshot;
        }
    }

    /**
     * Posts one public event and discards response bodies. Plain HTTP is accepted only on literal
     * loopback for test receivers without credentials.
     *
     * @param point public point ID
     * @param event pending transition
     * @return true for acknowledged 2xx, false for unavailable credentials, configuration or
     *     delivery
     */
    boolean send(String point, RunnerLedger.Event event) {
        try {
            var endpoint =
                    URI.create(
                            Objects.requireNonNull(secrets.apply(config.webhookUrlEnvironment())));
            boolean local =
                    ("127.0.0.1".equals(endpoint.getHost()) || "[::1]".equals(endpoint.getHost()))
                            && "http".equals(endpoint.getScheme())
                            && config.webhookTokenEnvironment() == null;
            if (endpoint.getHost() == null
                    || endpoint.getRawUserInfo() != null
                    || endpoint.getFragment() != null
                    || !("https".equals(endpoint.getScheme()) || local)) return false;
            var data = new LinkedHashMap<String, Object>();
            data.put("id", event.id);
            data.put("point", point);
            data.put("profile", event.profile);
            data.put("event", event.kind);
            data.put("timestamp", event.at);
            var req =
                    HttpRequest.newBuilder(endpoint)
                            .timeout(Duration.ofSeconds(4))
                            .header("Content-Type", "application/json")
                            .header("Idempotency-Key", event.id.toString());
            if (config.webhookTokenEnvironment() != null) {
                var token = secrets.apply(config.webhookTokenEnvironment());
                if (token == null || token.isBlank()) return false;
                req.header("Authorization", "Bearer " + token);
            }
            int code =
                    http.send(
                                    req.POST(
                                                    HttpRequest.BodyPublishers.ofString(
                                                            new Gson().toJson(data)))
                                            .build(),
                                    HttpResponse.BodyHandlers.discarding())
                            .statusCode();
            return code >= 200 && code < 300;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    /** Releases HTTP workers and pending exchanges on shutdown. */
    @Override
    public void close() {
        http.close();
    }
}
