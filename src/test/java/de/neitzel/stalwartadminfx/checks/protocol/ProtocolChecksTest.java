package de.neitzel.stalwartadminfx.checks.protocol;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.stalwartadminfx.checks.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.*;
import java.nio.file.Path;
import java.time.*;
import java.util.UUID;

class ProtocolChecksTest {
    @Test
    void tcpAndWrongSmtpGreetingAreIndependentFindings(@TempDir Path dir) throws Exception {
        try (var listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress());
                var engine = new CheckEngine(dir, Clock.systemUTC())) {
            Thread server =
                    Thread.startVirtualThread(
                            () -> {
                                try {
                                    try (var tcp = listener.accept()) {}
                                    try (var peer = listener.accept()) {
                                        peer.getOutputStream()
                                                .write(
                                                        "* OK IMAP ready\r\n"
                                                                .getBytes(
                                                                        java.nio.charset
                                                                                .StandardCharsets
                                                                                .US_ASCII));
                                    }
                                } catch (Exception ex) {
                                    throw new AssertionError(ex);
                                }
                            });
            var target =
                    new ProtocolTarget(
                            UUID.randomUUID(),
                            "SMTP fixture",
                            "smtp",
                            ProtocolTarget.Method.SMTP,
                            "localhost",
                            listener.getLocalPort(),
                            null,
                            null,
                            null,
                            5,
                            14);
            var plan = ProtocolChecks.plan(target, CheckPlan.Point.DESKTOP, null);
            var run =
                    engine.start(plan, CheckPlan.Source.MANUAL)
                            .completion()
                            .toCompletableFuture()
                            .join();
            assertEquals(CheckRun.Status.SUCCESS, run.steps().getFirst().status());
            assertEquals(CheckRun.Status.FAILED, run.steps().getLast().status());
            assertTrue(run.steps().getLast().evidence().contains("greeting"));
            server.join(2000);
        }
    }
}
