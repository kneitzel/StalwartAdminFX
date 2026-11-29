package de.neitzel.stalwartadminfx.checks.mail;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import jakarta.mail.search.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/** Owns an authenticated IMAP connection and selects exactly one read-only folder. */
final class Inbox implements AutoCloseable {
    /** Connected mail store released when the observation ends. */
    private final Store store;
    /** Selected IMAP folder used for candidate lookup and verification. */
    private final Folder folder;

    /**
     * Opens the configured folder without requesting read-write or expunge rights.
     *
     * @param endpoint selected recipient or DSN endpoint
     * @param password runtime IMAP credential
     * @param deadline absolute connection deadline
     * @throws Exception for failure to connect, authenticate or select the folder
     */
    Inbox(MailTarget.Endpoint endpoint, String password, Instant deadline) throws Exception {
        store = MailTransports.session(endpoint, deadline).getStore("imap");
        try {
            store.connect(endpoint.host(), endpoint.port(), endpoint.login(), password);
            folder = store.getFolder(endpoint.mailbox().isEmpty() ? "INBOX" : endpoint.mailbox());
            folder.open(Folder.READ_ONLY);
        } catch (Exception failure) {
            store.close();
            throw failure;
        }
    }

    /**
     * Verifies a single exact Message-ID after the server's substring candidate search.
     *
     * @param marker complete generated Message-ID without brackets
     * @return true when the complete header was confirmed
     * @throws Exception on an IMAP search or header read failure
     */
    boolean received(String marker) throws Exception {
        for (var candidate :
                folder.search(new SubjectTerm(marker.substring(0, marker.indexOf('@')))))
            if (confirmed(candidate, marker)) return true;
        return false;
    }

    /**
     * Verifies a complete Message-ID in a candidate found through a non-unique search predicate.
     *
     * @param candidate message in the configured read-only folder
     * @param marker generated original Message-ID without brackets
     * @return true only for a single exact matching header
     * @throws MessagingException when the server cannot return the header
     */
    static boolean confirmed(Message candidate, String marker) throws MessagingException {
        return exact(candidate.getHeader("Message-ID"), marker);
    }

    /**
     * Reads delivery status notifications from the sender account and matches their original
     * headers.
     *
     * @param marker original generated Message-ID
     * @param address intended envelope recipient
     * @param started beginning of the sending run
     * @return true for a matching failed delivery report
     * @throws Exception if the folder, report or original headers cannot be read
     */
    boolean bounced(String marker, String address, Instant started) throws Exception {
        var filter =
                new AndTerm(
                        new HeaderTerm("Content-Type", "multipart/report"),
                        new ReceivedDateTerm(
                                ComparisonTerm.GE, Date.from(started.minusSeconds(86400))));
        var candidates = folder.search(filter);
        for (int i = candidates.length - 1; i >= 0; i--)
            if (dsn(candidates[i], marker, address)) return true;
        return false;
    }

    /**
     * Accepts only a failed DSN for both the exact original marker and intended final/original
     * recipient.
     *
     * @param report candidate MIME report
     * @param marker original generated Message-ID
     * @param recipient intended envelope address
     * @return true only for a failed delivery to this recipient concerning this message
     * @throws Exception if the report or MIME headers cannot be read
     */
    static boolean dsn(Part report, String marker, String recipient) throws Exception {
        if (!report.isMimeType("multipart/report")) return false;
        var contentType = new ContentType(report.getContentType());
        if (!"delivery-status".equalsIgnoreCase(contentType.getParameter("report-type"))
                || !(report.getContent() instanceof Multipart parts)) return false;
        boolean failed = false, original = false;
        for (int i = 0; i < parts.getCount(); i++) {
            var part = parts.getBodyPart(i);
            if (part.isMimeType("message/delivery-status")) {
                for (String block : limited(part).split("\\r?\\n\\r?\\n")) {
                    var headers =
                            new InternetHeaders(
                                    new ByteArrayInputStream(
                                            block.getBytes(StandardCharsets.ISO_8859_1)));
                    String action = headers.getHeader("Action", null);
                    if ("failed".equalsIgnoreCase(action)
                            && (recipient(headers.getHeader("Final-Recipient", null), recipient)
                                    || recipient(
                                            headers.getHeader("Original-Recipient", null),
                                            recipient))) failed = true;
                }
            } else if (part.isMimeType("text/rfc822-headers")
                    || part.isMimeType("message/rfc822")) {
                var headers =
                        new InternetHeaders(
                                new ByteArrayInputStream(
                                        limited(part).getBytes(StandardCharsets.ISO_8859_1)));
                original |= exact(headers.getHeader("Message-ID"), marker);
            }
        }
        return failed && original;
    }

    /**
     * Reads only a bounded prefix used for DSN fields or the original headers.
     *
     * @param part DSN data or original headers
     * @return the first 64 KiB decoded losslessly as ISO-8859-1
     * @throws Exception if the part cannot be read
     */
    private static String limited(Part part) throws Exception {
        try (var in = part.getInputStream()) {
            return new String(in.readNBytes(65536), StandardCharsets.ISO_8859_1);
        }
    }

    /**
     * Requires an RFC 3464 rfc822 recipient with the configured, complete envelope address.
     *
     * @param raw original or final recipient field
     * @param expected configured envelope address
     * @return true for a matching rfc822 recipient
     */
    private static boolean recipient(String raw, String expected) {
        if (raw == null) return false;
        String[] pair = raw.split(";", 2);
        return pair.length == 2
                && pair[0].strip().equalsIgnoreCase("rfc822")
                && pair[1].strip().equals(expected);
    }

    /**
     * Matches one complete Message-ID as transmitted in the RFC 5322 header.
     *
     * @param values all Message-ID field values
     * @param marker expected identifier without angle brackets
     * @return true for exactly one matching field
     */
    private static boolean exact(String[] values, String marker) {
        return values != null && values.length == 1 && values[0].strip().equals("<" + marker + ">");
    }

    /** Closes the selected folder without expunging any messages, then disconnects the store. */
    @Override
    public void close() {
        try {
            if (folder.isOpen()) folder.close(false);
        } catch (MessagingException ignored) {
        }
        try {
            store.close();
        } catch (MessagingException ignored) {
        }
    }
}
