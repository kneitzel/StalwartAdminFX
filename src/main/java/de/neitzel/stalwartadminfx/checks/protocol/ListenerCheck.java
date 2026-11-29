package de.neitzel.stalwartadminfx.checks.protocol;

import static de.neitzel.stalwartadminfx.checks.CheckPlan.Finding.*;

import de.neitzel.stalwartadminfx.checks.CheckPlan.Observation;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.*;
import java.util.*;

import javax.net.ssl.*;

/**
 * Executes a bounded, unauthenticated SMTP/IMAP greeting and TLS check at one configured endpoint.
 */
final class ListenerCheck {

    /** Exposes listener probes as stateless operations. */
    private ListenerCheck() {}

    /**
     * Opens the configured endpoint, respecting the absolute probe deadline.
     *
     * @param target listener address and port
     * @param deadline absolute connection deadline
     * @return connected socket owned by the caller
     * @throws IOException if the connection fails or the deadline elapses
     */
    private static Socket connect(ProtocolTarget target, Instant deadline) throws IOException {
        var socket = new Socket();
        try {
            socket.connect(
                    new InetSocketAddress(
                            target.address() == null ? target.host() : target.address(),
                            target.port()),
                    ProtocolChecks.remaining(deadline));
            socket.setSoTimeout(ProtocolChecks.remaining(deadline));
            return socket;
        } catch (IOException | RuntimeException failure) {
            socket.close();
            throw failure;
        }
    }

    /**
     * Measures TCP reachability without sending any application data.
     *
     * @param target listener address and port
     * @param deadline shared run deadline
     * @return successful reachability evidence
     * @throws IOException if the endpoint cannot be reached
     */
    static Observation tcp(ProtocolTarget target, Instant deadline) throws IOException {
        try (var socket = connect(target, deadline)) {
            return new Observation(SUCCESS, target.host() + ":" + socket.getPort());
        }
    }

    /**
     * Measures exactly the configured protocol, negotiating required TLS before using a secured service.
     *
     * @param target configured protocol and reference host
     * @param deadline shared run deadline
     * @return protocol outcome and selected public certificate evidence
     * @throws Exception if the connection, handshake or protocol exchange cannot complete
     */
    static Observation inspect(ProtocolTarget target, Instant deadline) throws Exception {
        var method = target.method();
        boolean smtp = method.name().startsWith("SMTP");
        boolean startTls = method.name().endsWith("STARTTLS");
        boolean implicit =
                method == ProtocolTarget.Method.TLS
                        || method == ProtocolTarget.Method.SMTPS
                        || method == ProtocolTarget.Method.IMAPS;
        try (var socket = connect(target, deadline)) {
            if (!implicit) {
                if (!greeting(socket, smtp)) return new Observation(FAILED, "greeting");
                if (!startTls) return new Observation(SUCCESS, smtp ? "SMTP 220" : "IMAP OK");
                if (!upgrade(socket, smtp)) return new Observation(FAILED, "STARTTLS");
            }
            var factory = SSLContext.getDefault().getSocketFactory();
            try (var tls =
                    (SSLSocket) factory.createSocket(socket, target.host(), target.port(), false)) {
                var parameters = tls.getSSLParameters();
                if (!ip(target.host()))
                    parameters.setServerNames(List.of(new SNIHostName(target.host())));
                tls.setSSLParameters(parameters);
                tls.setSoTimeout(ProtocolChecks.remaining(deadline));
                try {
                    tls.startHandshake();
                } catch (SSLHandshakeException rejected) {
                    for (Throwable t = rejected; t != null; t = t.getCause()) {
                        if (t instanceof java.security.cert.CertificateException
                                || t instanceof java.security.cert.CertPathValidatorException)
                            return new Observation(FAILED, "PKIX");
                    }
                    return new Observation(FAILED, "TLS handshake");
                }
                var chain = tls.getSession().getPeerCertificates();
                for (var certificate : chain) {
                    try {
                        ((X509Certificate) certificate).checkValidity();
                    } catch (java.security.cert.CertificateExpiredException
                            | java.security.cert.CertificateNotYetValidException invalidTime) {
                        return new Observation(FAILED, "X.509 validity");
                    }
                }
                var leaf = (X509Certificate) chain[0];
                if (!nameMatches(leaf, target.host()))
                    return new Observation(FAILED, "SAN ≠ " + target.host());
                Instant expiry =
                        Arrays.stream(chain)
                                .map(c -> ((X509Certificate) c).getNotAfter().toInstant())
                                .min(Instant::compareTo)
                                .orElseThrow();
                long days = Duration.between(Instant.now(), expiry).toDays();
                String evidence =
                        target.host()
                                + " · SAN ✓ · PKIX "
                                + chain.length
                                + " · "
                                + tls.getSession().getProtocol()
                                + " · "
                                + expiry
                                + " · "
                                + days
                                + " d · leaf "
                                + leaf.getNotAfter().toInstant()
                                + " · SHA-256 "
                                + java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded()));
                if (implicit && method != ProtocolTarget.Method.TLS && !greeting(tls, smtp))
                    return new Observation(FAILED, "greeting · " + evidence);
                return new Observation(days < target.warningDays() ? WARNING : SUCCESS, evidence);
            }
        }
    }

    /**
     * Checks the exact IP SAN or a DNS SAN with at most one full leftmost wildcard label.
     *
     * @param certificate peer leaf certificate
     * @param host expected reference hostname or IP literal
     * @return whether a relevant SAN matches
     * @throws Exception if the certificate SAN extension cannot be decoded
     */
    private static boolean nameMatches(X509Certificate certificate, String host) throws Exception {
        boolean ip = ip(host);
        var names = certificate.getSubjectAlternativeNames();
        if (names == null) return false;
        String expected = host.toLowerCase(Locale.ROOT);
        for (var pair : names) {
            if (!(pair.get(1) instanceof String name)) continue;
            if (ip
                    && pair.getFirst().equals(7)
                    && InetAddress.ofLiteral(host).equals(InetAddress.ofLiteral(name))) return true;
            if (!ip && pair.getFirst().equals(2)) {
                String dns = name.toLowerCase(Locale.ROOT);
                if (expected.equals(dns)) return true;
                int dot = expected.indexOf('.');
                if (dot > 0
                        && dns.startsWith("*.")
                        && !expected.startsWith("xn--")
                        && expected.substring(dot).equals(dns.substring(1))) return true;
            }
        }
        return false;
    }

    /**
     * Identifies numeric IP reference identifiers without DNS resolution.
     *
     * @param value DNS hostname or IP literal
     * @return whether the input is a numeric IP literal
     */
    private static boolean ip(String value) {
        try {
            InetAddress.ofLiteral(value);
            return true;
        } catch (IllegalArgumentException hostname) {
            return false;
        }
    }

    /**
     * Checks the greeting grammar without storing the free-form server banner.
     *
     * @param socket connected plain or TLS socket
     * @param smtp true for SMTP, false for IMAP
     * @return whether the peer greeted with the expected protocol
     * @throws IOException on a malformed, truncated or timed out response
     */
    private static boolean greeting(Socket socket, boolean smtp) throws IOException {
        return smtp
                ? smtpReply(socket, "220", null)
                : line(socket).matches("(?i)\\* (OK|PREAUTH)(?: .*)?");
    }

    /**
     * Negotiates RFC 3207 SMTP or RFC 2595 IMAP STARTTLS after requiring its advertisement.
     *
     * @param socket connected plaintext socket after greeting
     * @param smtp true for SMTP, false for IMAP
     * @return whether the peer accepted the advertised upgrade
     * @throws IOException if negotiation cannot be completed
     */
    private static boolean upgrade(Socket socket, boolean smtp) throws IOException {
        if (smtp) {
            command(socket, "EHLO localhost");
            if (!smtpReply(socket, "250", "STARTTLS")) return false;
            command(socket, "STARTTLS");
            return smtpReply(socket, "220", null);
        }
        command(socket, "a1 CAPABILITY");
        boolean supported = false;
        for (int i = 0; i < 64; i++) {
            var response = line(socket).toUpperCase(Locale.ROOT);
            if (response.startsWith("* CAPABILITY "))
                supported |= Arrays.asList(response.split(" +")).contains("STARTTLS");
            if (response.startsWith("A1 ")) {
                if (!supported || !response.matches("A1 OK(?: .*)?")) return false;
                command(socket, "a2 STARTTLS");
                return line(socket).matches("(?i)a2 OK(?: .*)?");
            }
        }
        return false;
    }

    /**
     * Reads a complete single- or multiline SMTP response with the expected code and optional keyword.
     *
     * @param socket connected SMTP socket
     * @param expected three-digit reply code
     * @param keyword required EHLO capability, or null
     * @return whether the complete response matches
     * @throws IOException on a failed or malformed exchange
     */
    private static boolean smtpReply(Socket socket, String expected, String keyword)
            throws IOException {
        boolean found = keyword == null;
        for (int i = 0; i < 64; i++) {
            String response = line(socket);
            if (!response.startsWith(expected)
                    || (response.length() > 3 && " -".indexOf(response.charAt(3)) < 0))
                return false;
            if (keyword != null && response.length() > 4)
                found |= response.substring(4).equalsIgnoreCase(keyword);
            if (response.length() == 3 || response.charAt(3) == ' ') return found;
        }
        return false;
    }

    /**
     * Sends only a fixed capability or transport-upgrade command.
     *
     * @param socket connection to the configured listener
     * @param text fixed protocol command without CRLF
     * @throws IOException if the command cannot be written
     */
    private static void command(Socket socket, String text) throws IOException {
        socket.getOutputStream().write((text + "\r\n").getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }

    /**
     * Consumes one bounded protocol line without buffering subsequent TLS bytes.
     *
     * @param socket connected protocol socket
     * @return response line without CRLF
     * @throws IOException on EOF, an oversized line or a transport failure
     */
    private static String line(Socket socket) throws IOException {
        var bytes = new ByteArrayOutputStream();
        while (bytes.size() < 4096) {
            int value = socket.getInputStream().read();
            if (value < 0) throw new EOFException();
            if (value == '\n')
                return bytes.toString(StandardCharsets.US_ASCII).replaceFirst("\\r$", "");
            bytes.write(value);
        }
        throw new IOException("Protocol line too long");
    }
}
