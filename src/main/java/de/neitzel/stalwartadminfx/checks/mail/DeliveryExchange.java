package de.neitzel.stalwartadminfx.checks.mail;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import de.neitzel.net.jmap.*;
import de.neitzel.net.jmap.core.*;
import de.neitzel.net.jmap.mail.*;
import de.neitzel.net.jmap.submission.SubmissionAccount;
import de.neitzel.stalwartadminfx.checks.protocol.ProtocolChecks;

import jakarta.mail.*;
import jakarta.mail.internet.*;

import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPTransport;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Executes one sending session and correlates a read-only observation at its intended target
 * account.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class DeliveryExchange implements MailChecks.Exchange {
    /** Configured sender, receiver and delivery path for this measurement. */
    private final MailTarget target;
    /** Resolves credential references at the point of use. */
    private final MailChecks.Secrets secrets;
    /** JMAP transports owned and closed by this exchange. */
    private final List<JmapClient> clients = new ArrayList<>();
    /** Start of the interval considered when searching for delivery-status notifications. */
    private final Instant started = Instant.now();
    /** Unique message identity for the SMTP submission path. */
    private final ProbeMarker smtpMarker = ProbeMarker.create();
    /** Authenticated JMAP mail account used to create the probe. */
    private MailAccount sender;
    /** Authenticated JMAP mail account used to verify receipt. */
    private MailAccount receiver;
    /** Submission capability of the authenticated sender. */
    private SubmissionAccount submissions;
    /** Server-authorized identity used for this JMAP submission. */
    private SubmissionAccount.Identity identity;
    /** Imported sender-side probe retained for submission and cleanup. */
    private ProbeEmail draft;
    /** Server's accepted submission, available after a successful send. */
    private SubmissionAccount.Submission accepted;
    /** Exact recipient copies verified by the probe marker. */
    private List<ProbeEmail> verified = List.of();
    /** Sender mailbox chosen for importing the JMAP probe. */
    private String drafts;
    /** Recipient mailbox chosen for JMAP receipt verification. */
    private String inboxId;
    /** Jakarta Mail settings for the configured SMTP endpoint. */
    private Session smtpSession;
    /** Connected SMTP transport owned until exchange cleanup. */
    private SMTPTransport smtp;
    /** Recipient IMAP folder inspected for the probe. */
    private Inbox inbox;
    /** Return-path IMAP folder inspected for matching delivery failures. */
    private Inbox bounces;

    /**
     * Obtains a required secret only when opening its configured endpoint.
     *
     * @param endpoint authenticated mail endpoint
     * @return runtime password or app password
     * @throws IllegalStateException when no secret is configured
     */
    private String password(MailTarget.Endpoint endpoint) {
        String secret = secrets.lookup(endpoint.credential());
        if (secret == null || secret.isEmpty())
            throw new IllegalStateException("Mail probe credential unavailable");
        return secret;
    }

    /**
     * Authenticates a new independent Standard JMAP session and selects its configured account.
     *
     * @param endpoint authenticated JMAP origin and account
     * @param deadline absolute connection deadline
     * @return scoped account with a verified session
     * @throws Exception if URI construction, discovery or account selection fails
     */
    private MailAccount openJmap(MailTarget.Endpoint endpoint, Instant deadline) throws Exception {
        URI origin = new URI("https", null, endpoint.host(), endpoint.port(), null, null, null);
        var client =
                new JmapClient(
                        origin,
                        Duration.between(Instant.now(), deadline),
                        Map.of(
                                origin,
                                () ->
                                        "Basic "
                                                + Base64.getEncoder()
                                                        .encodeToString(
                                                                (endpoint.login()
                                                                                + ":"
                                                                                + password(
                                                                                        endpoint))
                                                                        .getBytes(
                                                                                StandardCharsets
                                                                                        .UTF_8))));
        clients.add(client);
        var session = ProtocolChecks.await(client.discover(), deadline);
        String id =
                endpoint.accountId().isBlank()
                        ? session.primaryAccounts().get(MailAccount.CAPABILITY)
                        : endpoint.accountId();
        return new MailAccount(client, session, id);
    }

    /** {@inheritDoc} */
    @Override
    public void login(Instant deadline) throws Exception {
        var endpoint = target.sender();
        if (endpoint.method().smtp()) {
            smtpSession = MailTransports.session(endpoint, deadline);
            smtp = (SMTPTransport) smtpSession.getTransport("smtp");
            smtp.connect(endpoint.host(), endpoint.port(), endpoint.login(), password(endpoint));
            // Angus permits an anonymous connection when the server does not advertise AUTH.
            if (!smtp.supportsExtension("AUTH") && !smtp.supportsExtension("AUTH=LOGIN"))
                throw new AuthenticationFailedException("SMTP authentication unavailable");
        } else {
            sender = openJmap(endpoint, deadline);
            submissions = new SubmissionAccount(sender);
            identity =
                    ProtocolChecks.await(submissions.identityByEmail(endpoint.address()), deadline)
                            .orElseThrow();
            drafts =
                    endpoint.mailbox().isEmpty()
                            ? ProtocolChecks.await(sender.mailboxByRole("drafts"), deadline)
                                    .orElseThrow()
                            : endpoint.mailbox();
        }
    }

    /** {@inheritDoc} */
    @Override
    public MailChecks.Dispatch send(Instant deadline) throws Exception {
        if (smtp != null) return sendSmtp();
        try {
            draft =
                    ProtocolChecks.await(
                            sender.createProbe(
                                    drafts,
                                    target.sender().address(),
                                    target.recipient().address()),
                            deadline);
        } catch (InterruptedException stopped) {
            throw stopped;
        } catch (Exception unconfirmed) {
            return MailChecks.Dispatch.UNSENT;
        }
        try {
            accepted = ProtocolChecks.await(submissions.submit(identity, draft), deadline);
            return accepted.id().isPresent()
                    ? MailChecks.Dispatch.ACCEPTED
                    : MailChecks.Dispatch.REJECTED;
        } catch (InterruptedException stopped) {
            throw stopped;
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof JmapSetMethodException
                    || cause instanceof JmapHttpException http
                            && http.status() >= 400
                            && http.status() < 500
                    || cause instanceof JmapRequestException problem
                            && problem.status() >= 400
                            && problem.status() < 500) return MailChecks.Dispatch.REJECTED;
            return MailChecks.Dispatch.UNKNOWN;
        } catch (Exception lost) {
            return MailChecks.Dispatch.UNKNOWN;
        }
    }

    /**
     * Emits one message with a fixed generated Message-ID persisted across saveChanges().
     *
     * @return classified SMTP final acknowledgement
     * @throws Exception if the message cannot be constructed
     */
    private MailChecks.Dispatch sendSmtp() throws Exception {
        var msg =
                new MimeMessage(smtpSession) {
                    @Override
                    protected void updateMessageID() throws MessagingException {
                        setHeader("Message-ID", "<" + smtpMarker.messageId() + ">");
                    }
                };
        msg.setFrom(new InternetAddress(target.sender().address()));
        msg.setRecipient(
                Message.RecipientType.TO, new InternetAddress(target.recipient().address()));
        msg.setSubject(smtpMarker.subject(), "UTF-8");
        msg.setText("Delivery check.", "UTF-8");
        msg.setSentDate(new Date());
        msg.saveChanges();
        try {
            smtp.sendMessage(msg, msg.getAllRecipients());
            return MailChecks.Dispatch.ACCEPTED;
        } catch (MessagingException problem) {
            for (Exception ex = problem;
                    ex != null;
                    ex = ex instanceof MessagingException me ? me.getNextException() : null) {
                int code =
                        ex instanceof SMTPSendFailedException e
                                ? e.getReturnCode()
                                : ex instanceof SMTPAddressFailedException e
                                        ? e.getReturnCode()
                                        : 0;
                if (code >= 400 && code <= 599) return MailChecks.Dispatch.REJECTED;
            }
            return MailChecks.Dispatch.UNKNOWN;
        }
    }

    /** {@inheritDoc} */
    @Override
    public String marker() {
        return draft != null ? draft.messageId() : smtpMarker.messageId();
    }

    /** {@inheritDoc} */
    @Override
    public boolean received(Instant deadline) throws Exception {
        var endpoint = target.recipient();
        if (endpoint.method().imap()) {
            if (inbox == null) inbox = new Inbox(endpoint, password(endpoint), deadline);
            return inbox.received(marker());
        }
        if (receiver == null) {
            receiver = openJmap(endpoint, deadline);
            inboxId =
                    endpoint.mailbox().isEmpty()
                            ? ProtocolChecks.await(receiver.mailboxByRole("inbox"), deadline)
                                    .orElseThrow()
                            : endpoint.mailbox();
        }
        verified =
                ProtocolChecks.await(
                        draft != null
                                ? receiver.findReceived(inboxId, draft)
                                : receiver.findReceived(inboxId, smtpMarker),
                        deadline);
        return !verified.isEmpty();
    }

    /** {@inheritDoc} */
    @Override
    public boolean bounced(Instant deadline) throws Exception {
        if (accepted != null) {
            try {
                var report = ProtocolChecks.await(accepted.deliveryReport(), deadline);
                var row = report.objects().get(accepted.id().orElseThrow());
                if (row != null
                        && row.get("deliveryStatus") instanceof Map<?, ?> statuses
                        && statuses.get(target.recipient().address()) instanceof Map<?, ?> result
                        && "no".equals(result.get("delivered"))) return true;
            } catch (InterruptedException stopped) {
                throw stopped;
            } catch (Exception unavailable) {
                /* Optional sender-side report. Destination checking continues. */
            }
        }
        var endpoint = target.bounceMailbox();
        if (endpoint == null) return false;
        try {
            if (bounces == null) bounces = new Inbox(endpoint, password(endpoint), deadline);
            return bounces.bounced(marker(), target.recipient().address(), started);
        } catch (InterruptedException stopped) {
            throw stopped;
        } catch (Exception unavailable) {
            return false;
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean cleanup(Instant deadline) throws Exception {
        boolean complete = true;
        for (var copy : verified)
            complete &= removed(ProtocolChecks.await(copy.destroy(), deadline), copy.id());
        if (draft != null)
            complete &= removed(ProtocolChecks.await(draft.destroy(), deadline), draft.id());
        if (accepted != null && accepted.id().isPresent())
            complete &=
                    removed(
                            ProtocolChecks.await(accepted.destroy(), deadline),
                            accepted.id().orElseThrow());
        return complete;
    }

    /**
     * Confirms a targeted object removal or that it had already left the account.
     *
     * @param result JMAP set response
     * @param id exact ID previously observed in the account
     * @return true for destroyed or notFound
     */
    private static boolean removed(JmapSetResult result, String id) {
        return result.destroyed().contains(id)
                || "notFound".equals(result.notDestroyed().getOrDefault(id, Map.of()).get("type"));
    }

    /** {@inheritDoc} */
    @Override
    public void close() {
        if (inbox != null) inbox.close();
        if (bounces != null) bounces.close();
        if (smtp != null)
            try {
                smtp.close();
            } catch (MessagingException ignored) {
            }
        clients.forEach(JmapClient::close);
    }
}
