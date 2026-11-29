package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Observes cancellation of the actual HTTP response when the domain setup worker is interrupted.
 */
class DomainSetupCancellationTest {
    /** Creates the fixture for one setup cancellation test. */
    DomainSetupCancellationTest() {}

    /**
     * Interrupts an outstanding setup read and checks closure of the pending JMAP exchange.
     *
     * @throws Exception if the loopback read or cancellation coordination fails
     */
    @Test
    void interruptionClosesThePendingJmapReadOnTheWire() throws Exception {
        var opened = new CountDownLatch(1);
        var disconnected = new CountDownLatch(1);
        try (var server = new ProfileSessionsTest.Server("sysDomainQuery");
                var sessions =
                        new ProfileSessions(
                                ProfileSessionsTest.vault(new HashMap<>()), u -> {}, () -> {})) {
            DirectoryEditWireTest.installSchema(server);
            server.server.createContext(
                    "/api/account",
                    e ->
                            DirectoryEditWireTest.respond(
                                    e,
                                    Map.of(
                                            "edition",
                                            "community",
                                            "locale",
                                            "en",
                                            "permissions",
                                            List.of("sysDomainQuery", "sysDomainGet"))));
            server.server.createContext(
                    "/jmap/",
                    e -> {
                        try (e) {
                            e.getRequestBody().readAllBytes();
                            e.sendResponseHeaders(200, 0);
                            var spaces = new byte[8192];
                            Arrays.fill(spaces, (byte) ' ');
                            for (int i = 0; i < 1000; i++) {
                                e.getResponseBody().write(spaces);
                                e.getResponseBody().flush();
                                opened.countDown();
                                try {
                                    Thread.sleep(12);
                                } catch (InterruptedException stopped) {
                                    Thread.currentThread().interrupt();
                                    return;
                                }
                            }
                        } catch (IOException closed) {
                            disconnected.countDown();
                        }
                    });
            var context = sessions.connect(server.profile(), "fixtureKey", false).join();
            var failure = new AtomicReference<Throwable>();
            var worker =
                    Thread.startVirtualThread(
                            () -> {
                                try {
                                    DomainSetupWindow.readZone(
                                            sessions, context, "d", "example.test");
                                } catch (Throwable e) {
                                    failure.set(e);
                                }
                            });
            try {
                assertTrue(opened.await(5, TimeUnit.SECONDS));
                worker.interrupt();
                worker.join(3000);
                assertInstanceOf(InterruptedException.class, failure.get());
                assertTrue(disconnected.await(3, TimeUnit.SECONDS));
            } finally {
                worker.interrupt();
            }
        }
    }
}
