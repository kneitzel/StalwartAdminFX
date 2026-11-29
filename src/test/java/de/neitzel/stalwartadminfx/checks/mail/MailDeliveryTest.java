package de.neitzel.stalwartadminfx.checks.mail;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.stalwartadminfx.checks.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.*;
import java.util.*;

/** Exercises submission uncertainty, receipt polling, late delivery and bounce classification. */
class MailDeliveryTest {
    /** Creates the fixture for one delivery outcome test. */
    MailDeliveryTest() {}

    /**
     * Records an unknown submission once and closes the exchange without retry or cleanup.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the check cannot be executed or its result cannot be retrieved
     */
    @Test
    void unknownSubmissionRemainsSingleAndIsNeverRetriedOrCleaned(@TempDir Path dir)
            throws Exception {
        var exchange = new Stub();
        exchange.sent = MailChecks.Dispatch.UNKNOWN;
        try (var engine = new CheckEngine(dir, Clock.systemUTC())) {
            var run =
                    MailChecks.start(
                                    engine,
                                    fixture(),
                                    CheckPlan.Point.RUNNER,
                                    CheckPlan.Source.SCHEDULED,
                                    exchange)
                            .completion()
                            .toCompletableFuture()
                            .get();
            assertEquals(1, exchange.sends);
            assertTrue(exchange.closed);
            assertFalse(exchange.cleaned);
            assertEquals(CheckRun.Status.NO_MEASUREMENT, run.status());
            assertTrue(run.steps().getLast().evidence().contains("send-unknown"));
            assertEquals(
                    List.of("mail-sender-login", "mail-submit"),
                    run.steps().stream().map(CheckRun.Phase::name).toList());
        }
    }

    /**
     * Distinguishes missing, late, bounced, unavailable and successful receipt outcomes.
     *
     * @param dir isolated directory for the test workspace and its files
     * @throws Exception if the check cannot be executed or its result cannot be retrieved
     */
    @Test
    void receiptMissingLateBounceAndUnreadableAreDistinct(@TempDir Path dir) throws Exception {
        try (var engine = new CheckEngine(dir, Clock.systemUTC())) {
            var missing = run(engine, new Stub());
            assertEquals(CheckRun.Status.FAILED, missing.status());
            assertTrue(missing.steps().getLast().evidence().startsWith("receipt-missing"));
            var late =
                    run(
                            engine,
                            new Stub() {
                                /** Number of receipt polls, used to make the third one succeed. */
                                int poll;

                                /**
                                 * Simulates a receipt first becoming visible during late polling.
                                 *
                                 * @param d absolute deadline for this probe operation
                                 * @return true on the third poll
                                 */
                                @Override
                                public boolean received(Instant d) {
                                    return ++poll == 3;
                                }
                            });
            assertEquals(CheckRun.Status.WARNING, late.status());
            assertTrue(late.steps().getLast().evidence().startsWith("received-late"));
            var bounce =
                    run(
                            engine,
                            new Stub() {
                                /**
                                 * Simulates a delivery status notification arriving for the probe.
                                 *
                                 * @param d absolute deadline for this probe operation
                                 * @return true for a matched bounce
                                 */
                                @Override
                                public boolean bounced(Instant d) {
                                    return true;
                                }
                            });
            assertEquals(CheckRun.Status.FAILED, bounce.status());
            assertTrue(bounce.steps().getLast().evidence().startsWith("bounced"));
            var denied =
                    run(
                            engine,
                            new Stub() {
                                /**
                                 * Simulates denied mailbox access during receipt polling.
                                 *
                                 * @param d absolute deadline for this probe operation
                                 * @return receipt state if the mailbox is readable
                                 */
                                @Override
                                public boolean received(Instant d) {
                                    throw new IllegalStateException("private wire body");
                                }
                            });
            assertEquals(CheckRun.Status.NO_MEASUREMENT, denied.status());
            assertEquals("recipient-unavailable", denied.steps().getLast().evidence());
            var successful =
                    new Stub() {
                        /**
                         * Simulates immediate receipt at the target mailbox.
                         *
                         * @param d absolute deadline for this probe operation
                         * @return true for the matched receipt
                         */
                        @Override
                        public boolean received(Instant d) {
                            return true;
                        }
                    };
            var end = run(engine, successful);
            assertEquals(CheckRun.Status.SUCCESS, end.status());
            assertTrue(successful.cleaned);
            assertTrue(
                    end.steps().stream()
                            .allMatch(
                                    phase ->
                                            phase.ended() != null
                                                    && phase.point() == CheckPlan.Point.RUNNER));
        }
    }

    /**
     * Runs one scheduled mail check through the supplied fixture exchange.
     *
     * @param engine engine that records and executes the probe
     * @param stub fixture exchange determining the mail outcomes
     * @return completed check run
     * @throws Exception if the check cannot be executed or its result cannot be retrieved
     */
    CheckRun run(CheckEngine engine, Stub stub) throws Exception {
        return MailChecks.start(
                        engine, fixture(), CheckPlan.Point.RUNNER, CheckPlan.Source.SCHEDULED, stub)
                .completion()
                .toCompletableFuture()
                .get();
    }

    /**
     * Constructs the internal JMAP sender and recipient used by the delivery scenarios.
     *
     * @return configured loopback mail target
     */
    static MailTarget fixture() {
        var a =
                new MailTarget.Endpoint(
                        MailTarget.Method.JMAP,
                        "localhost",
                        443,
                        "test",
                        "owner@example.test",
                        "CHECK_PASSWORD",
                        "",
                        "");
        return new MailTarget(
                UUID.randomUUID(),
                "internal mail",
                "test-mail",
                MailTarget.Route.INTERNAL,
                a,
                a,
                null,
                6,
                1,
                1,
                true);
    }

    /** Scriptable mail exchange recording submissions, cleanup and resource closure. */
    static class Stub implements MailChecks.Exchange {
        /** Starts an accepted-submission scenario with no observed receipt or failure report. */
        Stub() {}

        /** Number of calls that attempted to submit the test message. */
        int sends;
        /** Whether the check engine closed the exchange. */
        boolean closed;
        /** Whether the exchange was asked to remove its delivered marker. */
        boolean cleaned;
        /** Submission outcome to return on dispatch. */
        MailChecks.Dispatch sent = MailChecks.Dispatch.ACCEPTED;

        /**
         * Accepts login against the in-memory exchange.
         *
         * @param d absolute deadline for this probe operation
         */
        public void login(Instant d) {}

        /**
         * Counts one submission and reports its configured outcome.
         *
         * @param d absolute deadline for this probe operation
         * @return scripted dispatch outcome
         */
        public MailChecks.Dispatch send(Instant d) {
            sends++;
            return sent;
        }

        /**
         * Supplies a stable probe message identity.
         *
         * @return fixture message marker
         */
        public String marker() {
            return "random@jmap-probe.invalid";
        }

        /**
         * Simulates the baseline mailbox without an observed receipt.
         *
         * @param d absolute deadline for this probe operation
         * @return false until overridden by the scenario
         */
        public boolean received(Instant d) {
            return false;
        }

        /**
         * Simulates the baseline mailbox without a failure report.
         *
         * @param d absolute deadline for this probe operation
         * @return false until overridden by the scenario
         */
        public boolean bounced(Instant d) {
            return false;
        }

        /**
         * Records the cleanup request after a successful observation.
         *
         * @param d absolute deadline for this probe operation
         * @return true to signal successful cleanup
         */
        public boolean cleanup(Instant d) {
            cleaned = true;
            return true;
        }

        /** Records release of the exchange at the end of a run. */
        public void close() {
            closed = true;
        }
    }
}
