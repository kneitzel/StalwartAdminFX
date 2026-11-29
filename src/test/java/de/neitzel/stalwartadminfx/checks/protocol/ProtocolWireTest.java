package de.neitzel.stalwartadminfx.checks.protocol;

import static de.neitzel.stalwartadminfx.checks.CheckPlan.Finding.*;
import static de.neitzel.stalwartadminfx.checks.protocol.ProtocolTarget.Method.*;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.*;

import de.neitzel.stalwartadminfx.checks.CheckPlan;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.xbill.DNS.*;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.time.*;
import java.util.*;

import javax.net.ssl.*;

/** Exercises DNS, TLS and STARTTLS probes against controlled network peers. */
class ProtocolWireTest {
    /** Creates the fixture for one protocol exchange test. */
    ProtocolWireTest() {}

    /**
     * Configures a probe endpoint with a five-second timeout and a certificate warning threshold.
     *
     * @param method protocol operation to exercise
     * @param host hostname to probe
     * @param port listener port of the protocol fixture
     * @param days remaining certificate lifetime that triggers a warning, in days
     * @return fixture protocol target
     */
    private ProtocolTarget target(ProtocolTarget.Method method, String host, int port, int days) {
        return new ProtocolTarget(
                UUID.randomUUID(),
                "Fixture",
                "sample",
                method,
                host,
                port,
                "127.0.0.1",
                null,
                null,
                5,
                days);
    }

    /**
     * Executes the final measured step of the runner plan with a bounded deadline.
     *
     * @param target configured protocol target
     * @return result of the protocol measurement
     * @throws Exception if the loopback peer or its measured protocol exchange fails
     */
    private CheckPlan.Observation observe(ProtocolTarget target) throws Exception {
        var step = ProtocolChecks.plan(target, CheckPlan.Point.RUNNER, null).steps().getLast();
        assertEquals(CheckPlan.Point.RUNNER, step.point());
        return ((CheckPlan.MeasuredProbe) step.probe()).observe(Instant.now().plusSeconds(5));
    }

    /**
     * Checks that a mail peer which omits STARTTLS never receives credentials.
     *
     * @throws Exception if the loopback peer or its measured protocol exchange fails
     */
    @Test
    void missingStarttlsNeverSendsAuthentication() throws Exception {
        try (var listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var commands = new java.util.concurrent.CopyOnWriteArrayList<String>();
            var server =
                    Thread.startVirtualThread(
                            () -> {
                                try (var peer = listener.accept()) {
                                    var output = new PrintWriter(peer.getOutputStream(), true);
                                    var input =
                                            new BufferedReader(
                                                    new InputStreamReader(peer.getInputStream()));
                                    output.print("220 mail.test ESMTP\r\n");
                                    output.flush();
                                    commands.add(input.readLine());
                                    output.print("250-mail.test\r\n250 AUTH PLAIN\r\n");
                                    output.flush();
                                    var line = input.readLine();
                                    if (line != null) commands.add(line);
                                } catch (IOException failure) {
                                    throw new UncheckedIOException(failure);
                                }
                            });
            var obs = observe(target(SMTP_STARTTLS, "localhost", listener.getLocalPort(), 14));
            assertEquals(FAILED, obs.finding());
            assertEquals("STARTTLS", obs.evidence());
            server.join(3000);
            assertEquals(List.of("EHLO localhost"), commands);
        }
    }

    /**
     * Checks trusted certificates, name matching and expiry separately from HTTP health status.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the loopback peer or its measured protocol exchange fails
     */
    @Test
    void trustedCertificateNameAndExpiryAreIndependentOfHealthStatus(@TempDir Path dir)
            throws Exception {
        var ssl = de.neitzel.stalwartadminfx.LoopbackTls.create(dir);
        var server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(ssl));
        server.createContext(
                "/healthz/live",
                ex -> {
                    try (ex) {
                        ex.sendResponseHeaders(200, -1);
                    }
                });
        server.createContext(
                "/healthz/ready",
                ex -> {
                    try (ex) {
                        ex.sendResponseHeaders(503, -1);
                    }
                });
        server.start();
        var prior = SSLContext.getDefault();
        try {
            int port = server.getAddress().getPort();
            var bad = observe(target(TLS, "localhost", port, 0));
            assertEquals(FAILED, bad.finding());
            assertEquals("PKIX", bad.evidence());
            SSLContext.setDefault(ssl);
            var name = observe(target(TLS, "wrong.test", port, 0));
            assertEquals(FAILED, name.finding());
            assertTrue(name.evidence().contains("SAN"));
            var warning = observe(target(TLS, "localhost", port, 14));
            assertEquals(WARNING, warning.finding());
            assertTrue(warning.evidence().contains("PKIX 1"));
            var ok = observe(target(TLS, "localhost", port, 0));
            assertEquals(SUCCESS, ok.finding());
            assertUpgrade(ssl, SMTP_STARTTLS);
            assertUpgrade(ssl, IMAP_STARTTLS);
            var live = observe(target(HTTPS_LIVE, "127.0.0.1", port, 0));
            assertEquals(SUCCESS, live.finding());
            assertTrue(live.evidence().contains("200"));
            var ready = observe(target(HTTPS_READY, "127.0.0.1", port, 0));
            assertEquals(FAILED, ready.finding());
            assertTrue(ready.evidence().contains("503"));
        } finally {
            SSLContext.setDefault(prior);
            server.stop(0);
        }
    }

    /**
     * Drives a loopback SMTP or IMAP peer through its STARTTLS negotiation and handshake.
     *
     * @param ssl TLS context for the test peer and client
     * @param method protocol operation to exercise
     * @throws Exception if the loopback peer or its measured protocol exchange fails
     */
    private void assertUpgrade(SSLContext ssl, ProtocolTarget.Method method) throws Exception {
        try (var endpoint = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var served = new java.util.concurrent.CompletableFuture<Void>();
            Thread.startVirtualThread(
                    () -> {
                        try (var raw = endpoint.accept()) {
                            var out = new PrintWriter(raw.getOutputStream(), false);
                            var in =
                                    new BufferedReader(new InputStreamReader(raw.getInputStream()));
                            if (method == SMTP_STARTTLS) {
                                out.print("220 Fixture ESMTP\r\n");
                                out.flush();
                                assertEquals("EHLO localhost", in.readLine());
                                out.print("250-localhost\r\n250 STARTTLS\r\n");
                                out.flush();
                                assertEquals("STARTTLS", in.readLine());
                                out.print("220 Ready\r\n");
                            } else {
                                out.print("* OK Fixture IMAP\r\n");
                                out.flush();
                                assertEquals("a1 CAPABILITY", in.readLine());
                                out.print("* CAPABILITY IMAP4rev1 STARTTLS\r\na1 OK listed\r\n");
                                out.flush();
                                assertEquals("a2 STARTTLS", in.readLine());
                                out.print("a2 OK Ready\r\n");
                            }
                            out.flush();
                            try (var session =
                                    (SSLSocket)
                                            ssl.getSocketFactory()
                                                    .createSocket(
                                                            raw,
                                                            "localhost",
                                                            endpoint.getLocalPort(),
                                                            false)) {
                                session.setUseClientMode(false);
                                session.startHandshake();
                            }
                            served.complete(null);
                        } catch (Throwable failure) {
                            served.completeExceptionally(failure);
                        }
                    });
            var result = observe(target(method, "localhost", endpoint.getLocalPort(), 0));
            assertEquals(SUCCESS, result.finding());
            served.get(5, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    /**
     * Checks each supported DNS record type reports its selected public data and resolver.
     *
     * @throws Exception if the loopback peer or its measured protocol exchange fails
     */
    @Test
    void allDnsKindsReportResolverAndSelectedPublicData() throws Exception {
        try (var server = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            var outcomes = List.of(DNS_MX, DNS_A, DNS_AAAA, DNS_SPF, DNS_DKIM, DNS_DMARC, DNS_SPF, DNS_DMARC);
            var responder =
                    Thread.startVirtualThread(
                            () -> {
                                try {
                                    int page=0;
                                    for (var method : outcomes) {
                                        byte[] buf = new byte[4096];
                                        var packet = new DatagramPacket(buf, buf.length);
                                        server.receive(packet);
                                        var req =
                                                new Message(Arrays.copyOf(buf, packet.getLength()));
                                        var q = req.getQuestion();
                                        var reply = new Message(req.getHeader().getID());
                                        reply.getHeader().setFlag(Flags.QR);
                                        reply.addRecord(q, Section.QUESTION);
                                        org.xbill.DNS.Record answer =
                                                switch (method) {
                                                    case DNS_MX ->
                                                            new MXRecord(
                                                                    q.getName(),
                                                                    DClass.IN,
                                                                    60,
                                                                    10,
                                                                    Name.fromString(
                                                                            "mx.example.test."));
                                                    case DNS_A ->
                                                            new ARecord(
                                                                    q.getName(),
                                                                    DClass.IN,
                                                                    60,
                                                                    InetAddress.ofLiteral(
                                                                            "192.0.2.20"));
                                                    case DNS_AAAA ->
                                                            new AAAARecord(
                                                                    q.getName(),
                                                                    DClass.IN,
                                                                    60,
                                                                    InetAddress.ofLiteral(
                                                                            "2001:db8::1"));
                                                    case DNS_SPF ->
                                                            new TXTRecord(
                                                                    q.getName(),
                                                                    DClass.IN,
                                                                    60,
                                                                    "v=spf1 -all");
                                                    case DNS_DKIM ->
                                                            new TXTRecord(
                                                                    q.getName(),
                                                                    DClass.IN,
                                                                    60,
                                                                    "v=DKIM1; p=dGVzdA==");
                                                    case DNS_DMARC ->
                                                            new TXTRecord(
                                                                    q.getName(),
                                                                    DClass.IN,
                                                                    60,
                                                                    "v=DMARC1; p=reject");
                                                    default -> throw new AssertionError();
                                                };
                                        if (method == DNS_SPF)
                                            answer = new TXTRecord(q.getName(),DClass.IN,60,"v=spf1 exists:%{l1r,}.example.org -all");
                                        reply.addRecord(answer, Section.ANSWER);
                                        if (page++ >= 6) reply.addRecord(new TXTRecord(q.getName(),DClass.IN,60,
                                                method == DNS_SPF ? "v=spf1 +all" : "v=DMARC1; p=none"),Section.ANSWER);
                                        byte[] out = reply.toWire();
                                        server.send(
                                                new DatagramPacket(
                                                        out,
                                                        out.length,
                                                        packet.getSocketAddress()));
                                    }
                                } catch (Exception ex) {
                                    throw new AssertionError(ex);
                                }
                            });
            int index=0;
            for (var method : outcomes) {
                var observed = observe(target(method, "fixture.test", server.getLocalPort(), 0));
                assertEquals(index++ < 6 ? SUCCESS : FAILED, observed.finding());
                assertTrue(observed.evidence().contains("127.0.0.1:" + server.getLocalPort()));
                assertFalse(observed.evidence().contains("dGVzdA=="));
            }
            responder.join(3000);
        }
    }
}
