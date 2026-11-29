package de.neitzel.stalwartadminfx.checks.protocol;

import java.net.InetAddress;
import java.util.Objects;
import java.util.UUID;

/**
 * An explicitly configured named diagnostic endpoint, serializable as one protocol-targets.json
 * entry.
 *
 * @param id stable target UUID used to partition history
 * @param name operator-facing target name
 * @param alias public history identifier
 * @param method selected check
 * @param host reference hostname for listeners and TLS, DNS owner name for DNS, or server origin
 *     host for authenticated probes
 * @param port configured listener, resolver or management HTTPS port
 * @param address optional numeric resolver address for DNS or explicit connection address for
 *     listener checks
 * @param serverProfile UUID of the Stalwart profile for authenticated probes, otherwise null
 * @param recipient configured controlled envelope recipient for server-side MX, otherwise null
 * @param timeoutSeconds shared positive run budget in seconds
 * @param warningDays certificate expiry warning threshold in days
 */
public record ProtocolTarget(
        UUID id,
        String name,
        String alias,
        Method method,
        String host,
        int port,
        String address,
        UUID serverProfile,
        String recipient,
        int timeoutSeconds,
        int warningDays) {
    /** Supported measurements on a single configured endpoint. */
    public enum Method {
        /** DNS mail exchangers. */
        DNS_MX,
        /** DNS IPv4 addresses. */
        DNS_A,
        /** DNS IPv6 addresses. */
        DNS_AAAA,
        /** Sender Policy Framework record. */
        DNS_SPF,
        /** DKIM key record at the explicitly configured selector owner. */
        DNS_DKIM,
        /** DMARC policy record at the explicitly configured policy owner. */
        DNS_DMARC,
        /** TCP connection. */
        TCP,
        /** Plain SMTP greeting. */
        SMTP,
        /** SMTP greeting, explicit STARTTLS negotiation and certificate. */
        SMTP_STARTTLS,
        /** Implicit TLS, certificate and SMTP greeting. */
        SMTPS,
        /** Plain IMAP greeting. */
        IMAP,
        /** IMAP greeting, explicit STARTTLS negotiation and certificate. */
        IMAP_STARTTLS,
        /** Implicit TLS, certificate and IMAP greeting. */
        IMAPS,
        /** Implicit TLS and certificate only. */
        TLS,
        /** Anonymous HTTPS Stalwart liveness. */
        HTTPS_LIVE,
        /** Anonymous HTTPS Stalwart readiness. */
        HTTPS_READY,
        /** Authenticated JMAP settings read. */
        JMAP_READ,
        /** Stalwart server-side direct SMTP delivery diagnostic, through recipient verification. */
        MX_DELIVERY;

        /**
         * Identifies DNS resolver probes.
         *
         * @return whether this diagnostic issues a DNS query at the configured resolver
         */
        public boolean dns() {
            return name().startsWith("DNS_");
        }

        /**
         * Identifies checks requiring a runtime server session.
         *
         * @return whether the selected Stalwart identity participates
         */
        public boolean authenticated() {
            return this == JMAP_READ || this == MX_DELIVERY;
        }
    }

    /**
     * Validates the target before it can generate any traffic.
     *
     * @param id stable UUID
     * @param name operator-facing name
     * @param alias public history identifier
     * @param method one method to run
     * @param host one exact DNS name or IP address
     * @param port explicit port from 1 to 65535
     * @param address optional numeric destination or resolver
     * @param serverProfile required owner for authenticated reads
     * @param recipient controlled mailbox used by MX_DELIVERY
     * @param timeoutSeconds overall deadline from 1 to 600 seconds
     * @param warningDays expiry warning threshold from 0 to 3650 days
     * @throws IllegalArgumentException for an invalid or incomplete endpoint
     * @throws NullPointerException when a required component is null
     */
    public ProtocolTarget {
        Objects.requireNonNull(id);
        Objects.requireNonNull(method);
        if (name.isBlank()
                || name.length() > 120
                || !alias.matches("[a-z][a-z0-9-]{0,63}")
                || host.isBlank()
                || host.length() > 253
                || !host.matches("[A-Za-z0-9_.:-]+")
                || port < 1
                || port > 65535
                || timeoutSeconds < 1
                || timeoutSeconds > 600
                || warningDays < 0
                || warningDays > 3650)
            throw new IllegalArgumentException("Invalid protocol target");
        if (address != null && !address.isBlank()) InetAddress.ofLiteral(address);
        else address = null;
        if (method.authenticated() && serverProfile == null)
            throw new IllegalArgumentException("Missing server profile");
        if (method == Method.MX_DELIVERY
                && (recipient == null || !recipient.matches("[^\\s@/<>]+@[^\\s@/<>]+")))
            throw new IllegalArgumentException("Missing controlled recipient");
    }

    /**
     * Identifies this configured measurement across restarts.
     *
     * @return stable UUID of the diagnostic target
     */
    @Override
    public UUID id() {
        return id;
    }

    /**
     * Names the check in the target selector.
     *
     * @return operator-facing name
     */
    @Override
    public String name() {
        return name;
    }

    /**
     * Names the target in persisted checkpoints.
     *
     * @return public target alias written to history
     */
    @Override
    public String alias() {
        return alias;
    }

    /**
     * Selects the read operation to perform.
     *
     * @return selected diagnostic method
     */
    @Override
    public Method method() {
        return method;
    }

    /**
     * Supplies the name used for endpoint or DNS verification.
     *
     * @return configured reference hostname or DNS owner name
     */
    @Override
    public String host() {
        return host;
    }

    /**
     * Supplies the single destination port.
     *
     * @return configured port
     */
    @Override
    public int port() {
        return port;
    }

    /**
     * Overrides the resolver or connection address.
     *
     * @return numeric resolver or connection address, or null
     */
    @Override
    public String address() {
        return address;
    }

    /**
     * Binds authenticated measurements to the designated Stalwart identity.
     *
     * @return bound Stalwart profile UUID, or null
     */
    @Override
    public UUID serverProfile() {
        return serverProfile;
    }

    /**
     * Supplies the recipient used by the direct MX diagnostic.
     *
     * @return controlled MX recipient, or null
     */
    @Override
    public String recipient() {
        return recipient;
    }

    /**
     * Limits the entire run, including all protocol phases.
     *
     * @return maximum run duration in seconds
     */
    @Override
    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    /**
     * Configures how soon before expiry the check reports a warning.
     *
     * @return expiry warning window in days
     */
    @Override
    public int warningDays() {
        return warningDays;
    }
}
