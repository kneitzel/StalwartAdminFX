package de.neitzel.stalwartadminfx;

import static de.neitzel.stalwartadminfx.checks.CheckPlan.Finding.*;

import de.neitzel.net.jmap.core.JmapReadResult;
import de.neitzel.net.jmap.stalwart.management.StalwartManagement;
import de.neitzel.stalwartadminfx.checks.CheckPlan.Observation;
import de.neitzel.stalwartadminfx.checks.protocol.*;

import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Binds authenticated checks to the verified current profile and its exact server origin. */
final class SessionProtocolChecks implements ProtocolChecks.Service {
    private final ProfileSessions sessions;

    /**
     * Binds authenticated probes to the current workbench session.
     * @param sessions workbench's session owner and credential boundary
     */
    SessionProtocolChecks(ProfileSessions sessions) {
        this.sessions = sessions;
    }

    /** {@inheritDoc} */
    @Override
    public Observation measure(ProtocolTarget target, Instant deadline) throws Exception {
        var owner = sessions.current();
        if (owner == null || !owner.profile().id().equals(target.serverProfile()))
            return new Observation(NO_MEASUREMENT, "profile");
        var origin = owner.profile().origin();
        int port =
                origin.getPort() != -1
                        ? origin.getPort()
                        : origin.getScheme().equals("https") ? 443 : 80;
        if (!origin.getHost().equalsIgnoreCase(target.host()) || port != target.port())
            return new Observation(NO_MEASUREMENT, "origin");
        String permission =
                target.method() == ProtocolTarget.Method.MX_DELIVERY
                        ? "liveDeliveryTest"
                        : "sysSystemSettingsGet";
        if (!owner.allows(permission)) return new Observation(NO_MEASUREMENT, permission);
        var cancel = new AtomicReference<Runnable>(() -> {});
        try {
            var guarded =
                    sessions.read(
                            owner,
                            active -> {
                                if (target.method() == ProtocolTarget.Method.JMAP_READ) {
                                    var read =
                                            new StalwartManagement(
                                                            active.client(),
                                                            active.session(),
                                                            active.accountId())
                                                    .settings();
                                    cancel.set(read::cancel);
                                    return read.result()
                                            .thenApply(
                                                    result ->
                                                            new Observation(
                                                                    result.status()
                                                                                            == JmapReadResult
                                                                                                    .Status
                                                                                                    .COMPLETE
                                                                                    && result.values()
                                                                                                    .size()
                                                                                            == 1
                                                                            ? SUCCESS
                                                                            : NO_MEASUREMENT,
                                                                    "x:SystemSettings/get · "
                                                                            + result.status()))
                                            .toCompletableFuture();
                                }
                                var outcome =
                                        new AtomicReference<>(
                                                new Observation(NO_MEASUREMENT, "MX"));
                                var stream =
                                        sessions.http(active)
                                                .diagnoseDelivery(
                                                        target.recipient(),
                                                        stage -> {
                                                            String type = stage.type();
                                                            if (type.equals("rcptToSuccess")
                                                                    || type.matches(
                                                                            "(mxLookup|deliveryAttempt|mtaStsVerify|tlsaLookup|ipLookup|connection|readGreeting|ehlo|startTls|daneVerify|mailFrom|rcptTo)Error")) {
                                                                outcome.set(
                                                                        new Observation(
                                                                                type.equals(
                                                                                                "rcptToSuccess")
                                                                                        ? SUCCESS
                                                                                        : FAILED,
                                                                                type
                                                                                        + " · "
                                                                                        + stage
                                                                                                .observedAt()
                                                                                        + (stage
                                                                                                                .elapsedMillis()
                                                                                                        == null
                                                                                                ? ""
                                                                                                : " · "
                                                                                                        + stage
                                                                                                                .elapsedMillis()
                                                                                                        + " ms")));
                                                            }
                                                        });
                                cancel.set(() -> stream.cancel(true));
                                return stream.thenApply(ignored -> outcome.get());
                            });
            return ProtocolChecks.await(guarded, deadline);
        } catch (ExecutionException unavailable) {
            return new Observation(
                    NO_MEASUREMENT,
                    target.method() == ProtocolTarget.Method.MX_DELIVERY
                            ? "MX stream"
                            : "JMAP transport");
        } finally {
            cancel.get().run();
        }
    }
}
