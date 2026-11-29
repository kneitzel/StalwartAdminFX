package de.neitzel.stalwartadminfx.checks.mail;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.util.*;

class InboxTest {
    @Test
    void confirmsOnlyFailedDsnForTheExactRecipientAndOriginalMessage() throws Exception {
        String marker = "generated@jmap-probe.invalid";
        String envelope =
                """
                From: postmaster@example.test
                To: sender@example.test
                Subject: delivery check
                MIME-Version: 1.0
                Content-Type: multipart/report; report-type=delivery-status; boundary="dsntest"

                --dsntest
                Content-Type: text/plain

                Not a success
                --dsntest
                Content-Type: message/delivery-status

                Reporting-MTA: dns; mx.example.test

                Final-Recipient: rfc822; destination@example.test
                Action: failed
                Status: 5.1.1

                --dsntest
                Content-Type: text/rfc822-headers

                Message-ID: <generated@jmap-probe.invalid>
                Subject: do not use this subject as delivery proof

                --dsntest--
                """;
        assertTrue(Inbox.dsn(message(envelope), marker, "destination@example.test"));
        assertFalse(Inbox.dsn(message(envelope), marker, "other@example.test"));
        assertFalse(
                Inbox.dsn(
                        message(envelope), "other@jmap-probe.invalid", "destination@example.test"));
        assertFalse(
                Inbox.dsn(
                        message(envelope.replace("Action: failed", "Action: delayed")),
                        marker,
                        "destination@example.test"));
    }

    @Test
    void similarlyTitledMessageInReadOnlyMailboxIsNotReceiptProof() throws Exception {
        String marker = "owner@jmap-probe.invalid";
        var candidate =
                message(
                        "Subject: JMAP delivery check owner\n"
                                + "Message-ID: <other@jmap-probe.invalid>\n\n");
        assertFalse(Inbox.confirmed(candidate, marker));
        candidate.setHeader("Message-ID", "<" + marker + ">");
        assertTrue(Inbox.confirmed(candidate, marker));
        candidate.addHeader("Message-ID", "<other@some.test>");
        assertFalse(Inbox.confirmed(candidate, marker));
    }

    private MimeMessage message(String source) throws Exception {
        return new MimeMessage(
                Session.getInstance(new Properties()),
                new ByteArrayInputStream(
                        source.replace("\n", "\r\n")
                                .getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    }
}
