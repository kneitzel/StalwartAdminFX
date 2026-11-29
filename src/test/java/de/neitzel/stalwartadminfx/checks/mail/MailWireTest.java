package de.neitzel.stalwartadminfx.checks.mail;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.stalwartadminfx.LoopbackTls;
import de.neitzel.stalwartadminfx.checks.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;

import javax.net.ssl.SSLContext;

/** Exercises mail submission at the boundary between SMTP peer replies and delivery evidence. */
class MailWireTest {
    /** Creates the fixture for one SMTP submission test. */
    MailWireTest() {}

    /**
     * Drops the final SMTP reply and checks that the submission remains ambiguous and is never replayed.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if fixture TLS, the SMTP peer or the check engine fails
     */
    @Test
    void lostSmtpFinalReplyCannotBeRetriedOrReportedAsRejection(@TempDir Path dir)
            throws Exception {
        verifySmtpPeer(dir, true);
    }

    /**
     * Checks that an SMTP peer without authentication cannot establish a sender-login result.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if fixture TLS, the SMTP peer or the check engine fails
     */
    @Test
    void smtpWithoutAuthenticationCannotProduceASenderLogin(@TempDir Path dir) throws Exception {
        verifySmtpPeer(dir, false);
    }

    /**
     * Runs the submission check against a loopback SMTP peer with configurable authentication.
     *
     * @param dir isolated directory for the test workspace and its files
     * @param auth whether the SMTP peer advertises authentication
     * @throws Exception if fixture TLS, the SMTP peer or the check engine fails
     */
    private static void verifySmtpPeer(Path dir, boolean auth) throws Exception {
        var tls = LoopbackTls.create(dir);
        var previous = SSLContext.getDefault();
        try (var server =
                        tls.getServerSocketFactory()
                                .createServerSocket(0, 1, InetAddress.getLoopbackAddress());
                var engine = new CheckEngine(dir, Clock.systemUTC());
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            SSLContext.setDefault(tls);
            server.setSoTimeout(60000);
            var peer =
                    executor.submit(
                            () -> {
                                try (var socket = server.accept()) {
                                    socket.setSoTimeout(60000);
                                    var in =
                                            new BufferedReader(
                                                    new InputStreamReader(
                                                            socket.getInputStream(),
                                                            StandardCharsets.US_ASCII));
                                    var out =
                                            new PrintWriter(
                                                    socket.getOutputStream(),
                                                    true,
                                                    StandardCharsets.US_ASCII);
                                    out.println("220 fixture ESMTP");
                                    assertTrue(in.readLine().startsWith("EHLO "));
                                    if (!auth) {
                                        out.println("250 fixture");
                                        return in.readLine();
                                    }
                                    out.print("250-fixture\r\n250 AUTH PLAIN\r\n");
                                    out.flush();
                                    assertTrue(in.readLine().startsWith("AUTH PLAIN"));
                                    out.println("235 authenticated");
                                    assertTrue(in.readLine().startsWith("MAIL FROM:"));
                                    out.println("250 ok");
                                    assertTrue(in.readLine().startsWith("RCPT TO:"));
                                    out.println("250 ok");
                                    assertEquals("DATA", in.readLine());
                                    out.println("354 begin");
                                    String line;
                                    String marker = null;
                                    while ((line = in.readLine()) != null && !line.equals(".")) {
                                        if (line.startsWith("Message-ID: <"))
                                            marker = line.substring(13, line.length() - 1);
                                    }
                                    assertEquals(".", line);
                                    return Objects.requireNonNull(marker);
                                }
                            });
            var from =
                    new MailTarget.Endpoint(
                            MailTarget.Method.SMTPS,
                            "127.0.0.1",
                            server.getLocalPort(),
                            "sender",
                            "sender@example.test",
                            "DUMMY",
                            "",
                            "");
            var target =
                    new MailTarget(
                            UUID.randomUUID(),
                            "wire",
                            "wire",
                            MailTarget.Route.INTERNAL,
                            from,
                            MailDeliveryTest.fixture().recipient(),
                            null,
                            85,
                            2,
                            1,
                            false);
            var run =
                    MailChecks.start(
                                    engine,
                                    target,
                                    CheckPlan.Point.RUNNER,
                                    CheckPlan.Source.SCHEDULED,
                                    k -> "test-password")
                            .completion()
                            .toCompletableFuture()
                            .get(90, TimeUnit.SECONDS);
            assertEquals(CheckRun.Status.NO_MEASUREMENT, run.status());
            if (!auth) {
                assertEquals("sender-unavailable", run.steps().getLast().evidence());
                assertEquals(1, run.steps().size());
                assertEquals("QUIT", peer.get(1, TimeUnit.SECONDS));
                return;
            }
            assertEquals(
                    "send-unknown " + peer.get(1, TimeUnit.SECONDS),
                    run.steps().getLast().evidence());
            server.setSoTimeout(200);
            assertThrows(SocketTimeoutException.class, server::accept);
        } finally {
            SSLContext.setDefault(previous);
        }
    }
}
