package de.neitzel.stalwartadminfx.checks.mail;

import jakarta.mail.internet.InternetAddress;

import java.util.*;

/**
 * Explicitly configured end-to-end mail measurement using dedicated sender and destination
 * accounts.
 *
 * @param id stable probe target UUID
 * @param name operator-visible display name
 * @param alias public target alias used by the journal
 * @param route operator-selected path from sender to destination
 * @param sender one authenticated JMAP or SMTP submission endpoint
 * @param recipient one JMAP or read-only IMAP destination mailbox
 * @param bounceMailbox optional read-only sender-side IMAP mailbox for delivery status reports
 * @param timeoutSeconds absolute budget for the complete run in seconds
 * @param receiptSeconds expected receipt interval after submission in seconds
 * @param graceSeconds additional interval for proving late arrival in seconds
 * @param cleanup whether to remove confirmed JMAP probe objects after verified receipt
 */
public record MailTarget(
        UUID id,
        String name,
        String alias,
        Route route,
        Endpoint sender,
        Endpoint recipient,
        Endpoint bounceMailbox,
        int timeoutSeconds,
        int receiptSeconds,
        int graceSeconds,
        boolean cleanup) {
    /**
     * Validates endpoints and enforces separate receipt and overall budgets.
     *
     * @param id stable probe target UUID
     * @param name operator-visible display name
     * @param alias public target alias used by the journal
     * @param route operator-selected path from sender to destination
     * @param sender one authenticated JMAP or SMTP submission endpoint
     * @param recipient one JMAP or read-only IMAP destination mailbox
     * @param bounceMailbox optional read-only sender-side IMAP mailbox for delivery status reports
     * @param timeoutSeconds absolute budget for the complete run in seconds
     * @param receiptSeconds expected receipt interval after submission in seconds
     * @param graceSeconds additional interval for proving late arrival in seconds
     * @param cleanup whether to remove confirmed JMAP probe objects after verified receipt
     * @throws IllegalArgumentException for an incompatible role or invalid time budget
     * @throws NullPointerException when required settings are absent
     */
    public MailTarget {
        Objects.requireNonNull(id);
        Objects.requireNonNull(route);
        Objects.requireNonNull(sender);
        Objects.requireNonNull(recipient);
        if (name.isBlank()
                || name.length() > 120
                || !alias.matches("[a-z][a-z0-9-]{0,63}")
                || sender.method().imap()
                || recipient.method().smtp()
                || bounceMailbox != null && !bounceMailbox.method().imap()
                || timeoutSeconds < 2
                || timeoutSeconds > 3600
                || receiptSeconds < 1
                || graceSeconds < 0
                || (long) receiptSeconds + graceSeconds >= timeoutSeconds)
            throw new IllegalArgumentException("Invalid mail check target");
    }

    /** Direction as configured by the operator for the two endpoints. */
    public enum Route {
        /** Both accounts are internal. */
        INTERNAL,
        /** Send from the internal installation to the external test mailbox. */
        OUTBOUND,
        /** Send from an external test sender to the internal mailbox. */
        INBOUND
    }

    /** Mail transport with authenticated TLS required. */
    public enum Method {
        /** JMAP over verified HTTPS. */
        JMAP,
        /** SMTP Submission using implicit TLS. */
        SMTPS,
        /** SMTP Submission with mandatory STARTTLS. */
        SMTP_STARTTLS,
        /** IMAP over implicit TLS. */
        IMAPS,
        /** IMAP with mandatory STARTTLS. */
        IMAP_STARTTLS;

        /**
         * Identifies sender-only SMTP endpoints.
         *
         * @return true for implicit or upgraded SMTP
         */
        public boolean smtp() {
            return this == SMTPS || this == SMTP_STARTTLS;
        }

        /**
         * Identifies read-only IMAP mailbox endpoints.
         *
         * @return true for implicit or upgraded IMAP
         */
        public boolean imap() {
            return this == IMAPS || this == IMAP_STARTTLS;
        }
    }

    /**
     * Non-secret settings of one test account on one verified service.
     *
     * @param method transport and TLS mode
     * @param host reference hostname used to authenticate the TLS peer
     * @param port single explicit TLS service port
     * @param login username for authenticated access
     * @param address configured envelope email address
     * @param credential name of the runtime secret containing the password or app password
     * @param mailbox IMAP folder name or JMAP mailbox ID, empty to select INBOX or the role
     * @param accountId JMAP account ID or empty for the logged-in primary mail account
     */
    public record Endpoint(
            Method method,
            String host,
            int port,
            String login,
            String address,
            String credential,
            String mailbox,
            String accountId) {
        /**
         * Validates the address, credential reference and literal service endpoint.
         *
         * @param method transport and TLS mode
         * @param host reference hostname used to authenticate the TLS peer
         * @param port single explicit TLS service port
         * @param login username for authenticated access
         * @param address configured envelope email address
         * @param credential name of the runtime secret containing the password or app password
         * @param mailbox IMAP folder name or JMAP mailbox ID, empty to select INBOX or the role
         * @param accountId JMAP account ID or empty for the logged-in primary mail account
         * @throws IllegalArgumentException for invalid non-secret settings
         * @throws NullPointerException when required settings are absent
         */
        public Endpoint {
            Objects.requireNonNull(method);
            if (!host.matches("[A-Za-z0-9_.:-]+")
                    || port < 1
                    || port > 65535
                    || login.isBlank()
                    || login.codePoints().anyMatch(Character::isISOControl)
                    || !credential.matches("[A-Za-z_][A-Za-z0-9_]{0,127}"))
                throw new IllegalArgumentException("Invalid service endpoint");
            try {
                var parsed = new InternetAddress(address, true);
                parsed.validate();
                if (parsed.isGroup()
                        || !address.equals(parsed.getAddress())
                        || address.codePoints().anyMatch(Character::isISOControl))
                    throw new IllegalArgumentException("Invalid mailbox address");
            } catch (jakarta.mail.internet.AddressException invalid) {
                throw new IllegalArgumentException("Invalid mailbox address");
            }
            mailbox = mailbox == null ? "" : mailbox;
            accountId = accountId == null ? "" : accountId;
            if (mailbox.codePoints().anyMatch(Character::isISOControl)
                    || accountId.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid mailbox");
        }
    }
}
