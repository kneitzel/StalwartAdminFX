package de.neitzel.stalwartadminfx.checks.mail;

import jakarta.mail.Session;

import java.io.IOException;
import java.net.*;
import java.time.Instant;
import java.util.Properties;

/** Configures origin-verified TLS and deadline-bounded socket operations for Angus Mail. */
final class MailTransports {

    /** Groups the transport factories used by mail measurements. */
    private MailTransports() {}

    /**
     * Creates a private SMTP or IMAP session with mandatory TLS and no protocol logging.
     *
     * @param endpoint configured transport and TLS policy
     * @param deadline maximum time to connect and read
     * @return configured per-run Jakarta Mail session
     * @throws IOException when the deadline has elapsed or the local route cannot be determined
     */
    static Session session(MailTarget.Endpoint endpoint, Instant deadline) throws IOException {
        var props = new Properties();
        boolean smtp = endpoint.method().smtp();
        String prefix = smtp ? "mail.smtp." : "mail.imap.";
        long remaining = deadline.toEpochMilli() - System.currentTimeMillis();
        if (remaining <= 0) throw new SocketTimeoutException();
        String timeout = Long.toString(Math.min(Integer.MAX_VALUE, remaining));
        for (String key : new String[] {"connectiontimeout", "timeout", "writetimeout"})
            props.setProperty(prefix + key, timeout);
        props.setProperty(prefix + "ssl.checkserveridentity", "true");
        if (endpoint.method() == MailTarget.Method.SMTPS
                || endpoint.method() == MailTarget.Method.IMAPS)
            props.setProperty(prefix + "ssl.enable", "true");
        else {
            props.setProperty(prefix + "starttls.enable", "true");
            props.setProperty(prefix + "starttls.required", "true");
        }
        if (smtp) {
            // Obtain the local interface chosen for this endpoint without sending any datagrams.
            // An SMTP address literal avoids an unbounded reverse DNS lookup of the desktop name.
            try (var route = new DatagramSocket()) {
                route.connect(new InetSocketAddress(endpoint.host(), endpoint.port()));
                var local = route.getLocalAddress();
                String value = local.getHostAddress().split("%", 2)[0];
                props.setProperty(
                        prefix + "localhost",
                        local instanceof Inet6Address ? "[IPv6:" + value + "]" : "[" + value + "]");
            }
            props.setProperty(prefix + "auth", "true");
            props.setProperty(prefix + "quitwait", "false");
        } else props.setProperty(prefix + "peek", "true");
        return Session.getInstance(props);
    }
}
