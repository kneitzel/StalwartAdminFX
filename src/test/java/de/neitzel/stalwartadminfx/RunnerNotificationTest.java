package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.sun.net.httpserver.*;

import de.neitzel.stalwartadminfx.checks.mail.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.net.ssl.SSLContext;

/** Exercises runner outage notifications over a channel independent of the monitored mail service. */
class RunnerNotificationTest {
    /** Creates the fixture for one runner notification test. */
    RunnerNotificationTest() {}

    /**
     * Restarts the runner and checks that a mail outage reaches an authenticated HTTPS notification
     * channel.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the runner or its HTTPS notification fixture fails
     */
    @Test
    void mailOutageReachesAnIndependentAuthenticatedHttpsChannelAfterRestart(@TempDir Path dir)
            throws Exception {
        var ssl = LoopbackTls.create(dir);
        var prior = SSLContext.getDefault();
        var webhook = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        webhook.setHttpsConfigurator(new HttpsConfigurator(ssl));
        var events = new CopyOnWriteArrayList<String>();
        var keys = new CopyOnWriteArrayList<String>();
        var credentials = new CopyOnWriteArrayList<String>();
        var deliveries = new CopyOnWriteArrayList<Integer>();
        webhook.createContext(
                "/alarm",
                ex -> {
                    try (ex) {
                        events.add(
                                new String(
                                        ex.getRequestBody().readAllBytes(),
                                        java.nio.charset.StandardCharsets.UTF_8));
                        keys.add(ex.getRequestHeaders().getFirst("Idempotency-Key"));
                        credentials.add(ex.getRequestHeaders().getFirst("Authorization"));
                        int response = events.size() == 1 ? 503 : 204;
                        deliveries.add(response);
                        System.out.println("Loopback notification " + Instant.now() + " HTTP " + response);
                        ex.sendResponseHeaders(response, -1);
                    }
                });
        webhook.start();
        SSLContext.setDefault(ssl);
        try {
            var profile = UUID.randomUUID();
            var source =
                    new MailTarget.Endpoint(
                            MailTarget.Method.SMTPS,
                            "127.0.0.1",
                            1,
                            "local.sender",
                            "sender@example.test",
                            "RUNNER_TEST_MISSING_KEY",
                            "",
                            "");
            var dest =
                    new MailTarget.Endpoint(
                            MailTarget.Method.JMAP,
                            "127.0.0.1",
                            1,
                            "local.target",
                            "destination@example.test",
                            "RUNNER_TEST_MISSING_KEY",
                            "",
                            "");
            MailTargets.save(
                    dir,
                    List.of(
                            new MailTarget(
                                    profile,
                                    "Mail",
                                    "mail-test",
                                    MailTarget.Route.INTERNAL,
                                    source,
                                    dest,
                                    null,
                                    4,
                                    1,
                                    0,
                                    false)));
            Files.writeString(
                    dir.resolve("runner.json"),
                    new Gson()
                            .toJson(
                                    Map.of(
                                            "point",
                                            "point-a",
                                            "heartbeatSeconds",
                                            2,
                                            "staleSeconds",
                                            10,
                                            "webhookUrlEnvironment",
                                            "ENDPOINT",
                                            "webhookTokenEnvironment",
                                            "TOKEN",
                                            "schedules",
                                            List.of(
                                                    Map.of(
                                                            "profile",
                                                            profile,
                                                            "intervalSeconds",
                                                            120,
                                                            "retentionDays",
                                                            7,
                                                            "failures",
                                                            1)))));
            var clock = new RunnerTest.SetClock(Instant.now());
            var env =
                    Map.of(
                            "ENDPOINT",
                            "https://localhost:" + webhook.getAddress().getPort() + "/alarm",
                            "TOKEN",
                            "secret-marker");
            try (var runner = new ScheduledRunner(dir, clock, env::get)) {
                runner.tick();
                runner.drain();
                runner.collect();
                runner.drain();
                runner.collect();
            }
            assertEquals(List.of(503), deliveries);
            try (var runner = new ScheduledRunner(dir, clock, env::get)) {
                runner.tick();
                runner.drain();
                runner.collect();
                assertEquals(List.of(503, 204), deliveries);
                // Cross the retry window without a heartbeat gap or another scheduled mail check.
                for (int step = 0; step < 7; step++) {
                    clock.advance(5);
                    runner.tick();
                    runner.drain();
                    runner.collect();
                }
                assertEquals(List.of(503, 204), deliveries);
                assertEquals(
                        1,
                        de.neitzel.stalwartadminfx.checks.CheckEngine.snapshot(
                                        dir.resolve("runner/checks"))
                                .size());
            }
            assertEquals(2, events.size());
            assertNotNull(keys.getFirst());
            assertEquals(UUID.fromString(keys.getFirst()).toString(), keys.getLast());
            assertEquals(keys.getFirst(), com.google.gson.JsonParser.parseString(events.getFirst())
                    .getAsJsonObject().get("id").getAsString());
            assertEquals(events.getFirst(), events.getLast());
            assertTrue(events.getFirst().contains("ALARM"));
            assertEquals(List.of("Bearer secret-marker", "Bearer secret-marker"), credentials);
            for (var text :
                    List.of(
                            events.getFirst(),
                            Files.readString(dir.resolve("runner/state.json")),
                            Files.readString(dir.resolve("runner/checks/history.json")))) {
                assertFalse(text.contains("secret-marker"));
                assertFalse(text.contains("example.test"));
                assertFalse(text.contains("MISSING_KEY"));
            }
        } finally {
            webhook.stop(0);
            SSLContext.setDefault(prior);
        }
    }
}
