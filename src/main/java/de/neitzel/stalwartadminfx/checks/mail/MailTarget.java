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

    /**
     * Supplies the stable probe target UUID.
     *
     * @return stable probe target UUID
     */
    @Override
    public UUID id() {
        return id;
    }

    /**
     * Supplies the operator-visible display name.
     *
     * @return operator-visible display name
     */
    @Override
    public String name() {
        return name;
    }

    /**
     * Supplies the public target alias used by the journal.
     *
     * @return public target alias used by the journal
     */
    @Override
    public String alias() {
        return alias;
    }

    /**
     * Supplies the operator-selected path from sender to destination.
     *
     * @return operator-selected path from sender to destination
     */
    @Override
    public Route route() {
        return route;
    }

    /**
     * Supplies the one authenticated JMAP or SMTP submission endpoint.
     *
     * @return one authenticated JMAP or SMTP submission endpoint
     */
    @Override
    public Endpoint sender() {
        return sender;
    }

    /**
     * Supplies the one JMAP or read-only IMAP destination mailbox.
     *
     * @return one JMAP or read-only IMAP destination mailbox
     */
    @Override
    public Endpoint recipient() {
        return recipient;
    }

    /**
     * Supplies the optional read-only sender-side IMAP mailbox for delivery status reports.
     *
     * @return optional read-only sender-side IMAP mailbox for delivery status reports
     */
    @Override
    public Endpoint bounceMailbox() {
        return bounceMailbox;
    }

    /**
     * Supplies the absolute budget for the complete run in seconds.
     *
     * @return absolute budget for the complete run in seconds
     */
    @Override
    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    /**
     * Supplies the expected receipt interval after submission in seconds.
     *
     * @return expected receipt interval after submission in seconds
     */
    @Override
    public int receiptSeconds() {
        return receiptSeconds;
    }

    /**
     * Supplies the additional interval for proving late arrival in seconds.
     *
     * @return additional interval for proving late arrival in seconds
     */
    @Override
    public int graceSeconds() {
        return graceSeconds;
    }

    /**
     * Returns the explicit cleanup policy for confirmed JMAP objects.
     *
     * @return whether to remove confirmed JMAP probe objects after verified receipt
     */
    @Override
    public boolean cleanup() {
        return cleanup;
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

        /**
         * Supplies the transport and TLS mode.
         *
         * @return transport and TLS mode
         */
        @Override
        public Method method() {
            return method;
        }

        /**
         * Supplies the reference hostname used to authenticate the TLS peer.
         *
         * @return reference hostname used to authenticate the TLS peer
         */
        @Override
        public String host() {
            return host;
        }

        /**
         * Supplies the single explicit TLS service port.
         *
         * @return single explicit TLS service port
         */
        @Override
        public int port() {
            return port;
        }

        /**
         * Supplies the username for authenticated access.
         *
         * @return username for authenticated access
         */
        @Override
        public String login() {
            return login;
        }

        /**
         * Supplies the configured envelope email address.
         *
         * @return configured envelope email address
         */
        @Override
        public String address() {
            return address;
        }

        /**
         * Supplies the name of the runtime secret containing the password or app password.
         *
         * @return name of the runtime secret containing the password or app password
         */
        @Override
        public String credential() {
            return credential;
        }

        /**
         * Supplies the IMAP folder name or JMAP mailbox ID, empty to select INBOX or the role.
         *
         * @return IMAP folder name or JMAP mailbox ID, empty to select INBOX or the role
         */
        @Override
        public String mailbox() {
            return mailbox;
        }

        /**
         * Supplies the JMAP account ID or empty for the logged-in primary mail account.
         *
         * @return JMAP account ID or empty for the logged-in primary mail account
         */
        @Override
        public String accountId() {
            return accountId;
        }
    }
}
