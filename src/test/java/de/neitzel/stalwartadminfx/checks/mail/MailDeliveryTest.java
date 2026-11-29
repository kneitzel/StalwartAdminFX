package de.neitzel.stalwartadminfx.checks.mail;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.stalwartadminfx.checks.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.*;
import java.util.*;

class MailDeliveryTest {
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
                                int poll;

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
                                @Override
                                public boolean received(Instant d) {
                                    throw new IllegalStateException("private wire body");
                                }
                            });
            assertEquals(CheckRun.Status.NO_MEASUREMENT, denied.status());
            assertEquals("recipient-unavailable", denied.steps().getLast().evidence());
            var successful =
                    new Stub() {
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

    CheckRun run(CheckEngine engine, Stub stub) throws Exception {
        return MailChecks.start(
                        engine, fixture(), CheckPlan.Point.RUNNER, CheckPlan.Source.SCHEDULED, stub)
                .completion()
                .toCompletableFuture()
                .get();
    }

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

    static class Stub implements MailChecks.Exchange {
        int sends;
        boolean closed, cleaned;
        MailChecks.Dispatch sent = MailChecks.Dispatch.ACCEPTED;

        public void login(Instant d) {}

        public MailChecks.Dispatch send(Instant d) {
            sends++;
            return sent;
        }

        public String marker() {
            return "random@jmap-probe.invalid";
        }

        public boolean received(Instant d) {
            return false;
        }

        public boolean bounced(Instant d) {
            return false;
        }

        public boolean cleanup(Instant d) {
            cleaned = true;
            return true;
        }

        public void close() {
            closed = true;
        }
    }
}
