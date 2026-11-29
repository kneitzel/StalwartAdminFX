package de.neitzel.stalwartadminfx.checks.mail;

import static de.neitzel.stalwartadminfx.checks.CheckPlan.Finding.*;

import de.neitzel.stalwartadminfx.checks.*;
import de.neitzel.stalwartadminfx.checks.CheckPlan.Observation;

import java.io.IOException;
import java.time.*;
import java.util.*;

/**
 * Starts a single, non-retrying submission with separate sender, acceptance and receipt evidence.
 */
public final class MailChecks {

    /** Provides stateless assembly of mail-delivery check plans. */
    private MailChecks() {}

    /**
     * Resolves a sensitive password only in the active process and only for its configured account.
     */
    @FunctionalInterface
    public interface Secrets {
        /**
         * Supplies the credential for an explicitly configured reference.
         *
         * @param reference public credential name from the endpoint catalog
         * @return runtime password or app password, null when unavailable
         */
        String lookup(String reference);
    }

    /** Single submitted message's accepted, rejected or uncertain acknowledgement. */
    enum Dispatch {
        /** The server returned a positive submission acknowledgement. */
        ACCEPTED,
        /** The server explicitly refused submission. */
        REJECTED,
        /** A submission was attempted but no definitive acknowledgement arrived. */
        UNKNOWN,
        /** Draft preparation failed before any submission request. */
        UNSENT
    }

    /** Per-run transport resources. Only exact verified recipient matches can be removed. */
    interface Exchange extends AutoCloseable {
        /**
         * Authenticates and selects the sending identity before submission.
         *
         * @param deadline latest authentication time
         * @throws Exception if the session cannot authenticate
         */
        void login(Instant deadline) throws Exception;

        /**
         * Emits at most one probe to the configured recipient.
         *
         * @param deadline latest submission time
         * @return submission acknowledgement or explicitly unknown outcome
         * @throws Exception if the transport is interrupted or the probe cannot be constructed
         */
        Dispatch send(Instant deadline) throws Exception;

        /**
         * Returns the uniquely generated Message-ID without brackets.
         *
         * @return unique RFC 5322 Message-ID without angle brackets
         */
        String marker();

        /**
         * Searches the configured recipient mailbox without mutating message state.
         *
         * @param deadline absolute end of observation
         * @return true when an exact header was verified in the destination mailbox
         * @throws Exception if destination data cannot be read
         */
        boolean received(Instant deadline) throws Exception;

        /**
         * Checks correlated sender-side delivery status, if available.
         *
         * @param deadline absolute end of observation
         * @return true for a recipient-specific negative delivery status or matched failed DSN
         * @throws Exception if observation is interrupted or fails
         */
        boolean bounced(Instant deadline) throws Exception;

        /**
         * Deletes confirmed JMAP handles only after verified receipt and explicit opt-in.
         *
         * @param deadline latest cleanup completion
         * @return true when all eligible objects have been removed or were already absent
         * @throws Exception if a targeted removal cannot complete
         */
        boolean cleanup(Instant deadline) throws Exception;

        /** Closes resources without expunging read-only folders. */
        @Override
        void close();
    }

    /**
     * Starts one manual or scheduled delivery test using dedicated transport instances.
     *
     * @param engine open journal owner
     * @param target validated non-secret settings
     * @param point DESKTOP or RUNNER measurement point
     * @param source manual or scheduled origin
     * @param secrets runtime password provider
     * @return run identity and terminal checkpoint after transport cleanup
     * @throws IOException if the initial journal write fails
     * @throws IllegalArgumentException if SERVER is supplied as the local execution point
     */
    public static CheckEngine.Handle start(
            CheckEngine engine,
            MailTarget target,
            CheckPlan.Point point,
            CheckPlan.Source source,
            Secrets secrets)
            throws IOException {
        return start(
                engine,
                target,
                point,
                source,
                new DeliveryExchange(target, Objects.requireNonNull(secrets)));
    }

    /**
     * Wires one owned exchange to one engine run, releasing it on every outcome.
     *
     * @param engine checkpoint and run owner
     * @param target explicit delivery path
     * @param point desktop or headless measurement location
     * @param source manual or scheduled trigger
     * @param exchange transport resources for this run
     * @return handle covering the execution and transport teardown
     * @throws IOException if the journal cannot persist the new run
     * @throws IllegalArgumentException for a server-side measurement point
     */
    static CheckEngine.Handle start(
            CheckEngine engine,
            MailTarget target,
            CheckPlan.Point point,
            CheckPlan.Source source,
            Exchange exchange)
            throws IOException {
        if (point == CheckPlan.Point.SERVER)
            throw new IllegalArgumentException("Expected desktop or runner");
        var acceptedAt = new java.util.concurrent.atomic.AtomicReference<Instant>();
        var steps = new ArrayList<CheckPlan.Step>();
        steps.add(
                step(
                        "mail-sender-login",
                        point,
                        d -> {
                            try {
                                exchange.login(
                                        d.minusSeconds(
                                                target.receiptSeconds() + target.graceSeconds()));
                                return new Observation(SUCCESS, "route-" + target.route().name());
                            } catch (InterruptedException stopped) {
                                throw stopped;
                            } catch (Exception unavailable) {
                                return new Observation(NO_MEASUREMENT, "sender-unavailable");
                            }
                        }));
        steps.add(
                step(
                        "mail-submit",
                        point,
                        d -> {
                            var sendDeadline =
                                    d.minusSeconds(target.receiptSeconds() + target.graceSeconds());
                            if (!Instant.now().isBefore(sendDeadline))
                                return new Observation(NO_MEASUREMENT, "not-submitted");
                            var outcome = exchange.send(sendDeadline);
                            if (outcome == Dispatch.ACCEPTED) acceptedAt.set(Instant.now());
                            return switch (outcome) {
                                case ACCEPTED ->
                                        new Observation(SUCCESS, "accepted " + exchange.marker());
                                case UNSENT -> new Observation(NO_MEASUREMENT, "not-submitted");
                                case REJECTED -> new Observation(FAILED, "send-rejected");
                                case UNKNOWN ->
                                        new Observation(
                                                NO_MEASUREMENT,
                                                "send-unknown " + exchange.marker());
                            };
                        }));
        steps.add(step("mail-receipt", point, d -> receipt(target, exchange, acceptedAt.get(), d)));
        if (target.cleanup())
            steps.add(
                    step(
                            "mail-cleanup",
                            point,
                            d ->
                                    new Observation(
                                            exchange.cleanup(d) ? SUCCESS : WARNING, "cleanup")));
        var plan =
                new CheckPlan(
                        target.id(),
                        target.alias(),
                        Duration.ofSeconds(target.timeoutSeconds()),
                        steps);
        try {
            var handle = engine.start(plan, source);
            return new CheckEngine.Handle(
                    handle.id(), handle.completion().whenComplete((r, e) -> exchange.close()));
        } catch (IOException | RuntimeException failure) {
            exchange.close();
            throw failure;
        }
    }

    /**
     * Waits through the configured arrival window and optional grace period for an exact
     * confirmation.
     *
     * @param target receipt and grace intervals
     * @param exchange active sender and recipient handles
     * @param acceptedAt local time at which acceptance was confirmed
     * @param deadline absolute run deadline
     * @return destination evidence or a distinct missing, delayed, unmeasurable or bounced result
     * @throws Exception if interrupted or the delivery report cannot be read
     */
    private static Observation receipt(
            MailTarget target, Exchange exchange, Instant acceptedAt, Instant deadline)
            throws Exception {
        Instant expected = acceptedAt.plusSeconds(target.receiptSeconds());
        Instant grace = expected.plusSeconds(target.graceSeconds());
        Instant until = grace.isBefore(deadline) ? grace : deadline;
        while (Instant.now().isBefore(until)) {
            try {
                if (exchange.received(until)) {
                    Instant observed = Instant.now();
                    if (observed.isAfter(until))
                        return new Observation(FAILED, "receipt-missing " + exchange.marker());
                    boolean late = observed.isAfter(expected);
                    return new Observation(
                            late ? WARNING : SUCCESS,
                            (late ? "received-late " : "received ") + exchange.marker());
                }
            } catch (InterruptedException stopped) {
                throw stopped;
            } catch (Exception denied) {
                if (exchange.bounced(deadline))
                    return new Observation(FAILED, "bounced " + exchange.marker());
                return new Observation(NO_MEASUREMENT, "recipient-unavailable");
            }
            if (exchange.bounced(until))
                return new Observation(FAILED, "bounced " + exchange.marker());
            long remaining = Duration.between(Instant.now(), until).toMillis();
            if (remaining <= 0)
                return new Observation(FAILED, "receipt-missing " + exchange.marker());
            Thread.sleep(Math.min(500, remaining));
        }
        return new Observation(FAILED, "receipt-missing " + exchange.marker());
    }

    /**
     * Adapts a mail measurement to a timestamped shared-engine step.
     *
     * @param name public translation key suffix
     * @param point location where the probe runs
     * @param probe operation evaluated by the engine
     * @return timed step with semantic evidence
     */
    private static CheckPlan.Step step(
            String name, CheckPlan.Point point, CheckPlan.MeasuredProbe probe) {
        return new CheckPlan.Step(name, point, probe);
    }
}
