package de.neitzel.stalwartadminfx.checks.protocol;

import static de.neitzel.stalwartadminfx.checks.CheckPlan.Finding.*;

import de.neitzel.net.stalwart.http.StalwartAccess;
import de.neitzel.stalwartadminfx.checks.CheckPlan;
import de.neitzel.stalwartadminfx.checks.CheckPlan.Observation;

import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Creates JavaFX-independent diagnostic plans for an operator-configured endpoint. */
public final class ProtocolChecks {

    /** Assembles protocol check plans through the static factories. */
    private ProtocolChecks() {}

    /**
     * Runtime session provider. Implementations must bind the configured server profile and
     * terminate at the deadline.
     */
    @FunctionalInterface
    public interface Service {
        /**
         * Performs one authenticated settings read or Stalwart direct MX check.
         *
         * @param target configured management origin and expected profile
         * @param deadline last permitted completion time
         * @return sanitized observation without credentials, SMTP text or mailbox contents
         * @throws Exception on failed measurement or interruption
         */
        Observation measure(ProtocolTarget target, Instant deadline) throws Exception;
    }

    /**
     * Compiles one target into a plan usable by the desktop or standalone runner.
     *
     * @param target configured endpoint
     * @param point execution location, DESKTOP or RUNNER
     * @param service authenticated service adapter, or null when no session is available
     * @return ordered plan sharing one absolute deadline
     * @throws IllegalArgumentException if the caller supplies SERVER as the local execution point
     * @throws NullPointerException for a missing target or caller point
     */
    public static CheckPlan plan(ProtocolTarget target, CheckPlan.Point point, Service service) {
        Objects.requireNonNull(target);
        Objects.requireNonNull(point);
        if (point == CheckPlan.Point.SERVER)
            throw new IllegalArgumentException("Expected a local measurement point");
        String name = target.method().name().toLowerCase(Locale.ROOT).replace('_', '-');
        var steps = new ArrayList<CheckPlan.Step>();
        if (target.method().dns()) steps.add(step(name, point, d -> DnsCheck.inspect(target, d)));
        else if (target.method().authenticated())
            steps.add(
                    step(
                            name,
                            target.method() == ProtocolTarget.Method.MX_DELIVERY
                                    ? CheckPlan.Point.SERVER
                                    : point,
                            d ->
                                    service == null
                                            ? new Observation(NO_MEASUREMENT, "JMAP session")
                                            : service.measure(target, d)));
        else if (target.method() == ProtocolTarget.Method.HTTPS_LIVE
                || target.method() == ProtocolTarget.Method.HTTPS_READY)
            steps.add(step(name, point, d -> health(target, d)));
        else {
            steps.add(step("tcp", point, d -> ListenerCheck.tcp(target, d)));
            if (target.method() != ProtocolTarget.Method.TCP)
                steps.add(step(name, point, d -> ListenerCheck.inspect(target, d)));
        }
        return new CheckPlan(
                target.id(), target.alias(), Duration.ofSeconds(target.timeoutSeconds()), steps);
    }

    /**
     * Measures the certificate actually presented by one explicitly selected implicit TLS endpoint.
     * Shares the same PKIX, SAN and expiry checks as a protocol check plan.
     * @param target target with method {@link ProtocolTarget.Method#TLS}
     * @param deadline absolute connection and handshake deadline
     * @return verified certificate fingerprint and timing evidence or a classified failure
     * @throws IllegalArgumentException when the target does not specify implicit TLS
     * @throws Exception if the connection or certificate cannot be inspected
     */
    public static Observation certificate(ProtocolTarget target,Instant deadline) throws Exception {
        if(target.method()!=ProtocolTarget.Method.TLS)throw new IllegalArgumentException("An implicit TLS target is required");
        return ListenerCheck.inspect(target,deadline);
    }

    /**
     * Adapts an observation-producing measurement to the shared engine.
     *
     * @param name public measurement alias
     * @param point measurement location
     * @param probe detailed interruptible operation
     * @return an engine-compatible step
     */
    private static CheckPlan.Step step(
            String name, CheckPlan.Point point, CheckPlan.MeasuredProbe probe) {
        return new CheckPlan.Step(name, point, probe);
    }

    /**
     * Checks one anonymous HTTPS health endpoint and preserves the returned HTTP status.
     *
     * @param target configured HTTPS origin and health method
     * @param deadline absolute deadline
     * @return HTTP status and measured origin
     * @throws Exception if the HTTPS exchange fails
     */
    private static Observation health(ProtocolTarget target, Instant deadline) throws Exception {
        URI origin = new URI("https", null, target.host(), target.port(), null, null, null);
        try (var http =
                new StalwartAccess(origin, Duration.ofMillis(remaining(deadline)), () -> null)) {
            int code =
                    await(
                            target.method() == ProtocolTarget.Method.HTTPS_LIVE
                                    ? http.liveness()
                                    : http.readiness(),
                            deadline);
            return new Observation(code == 200 ? SUCCESS : FAILED, origin + " · HTTP " + code);
        }
    }

    /**
     * Computes a positive deadline-bound socket timeout or signals elapsed time.
     *
     * @param deadline absolute UTC deadline
     * @return remaining milliseconds capped at the socket timeout range
     * @throws java.net.SocketTimeoutException if the deadline has elapsed
     */
    static int remaining(Instant deadline) throws java.net.SocketTimeoutException {
        long ms = deadline.toEpochMilli() - System.currentTimeMillis();
        if (ms <= 0) throw new java.net.SocketTimeoutException();
        return (int) Math.min(Integer.MAX_VALUE, ms);
    }

    /**
     * Awaits a bounded asynchronous read and propagates interruption or deadline expiry to its
     * owner.
     *
     * @param <T> decoded response type
     * @param pending cancellable network operation
     * @param deadline latest completion time
     * @return operation result
     * @throws Exception if the read fails, the deadline expires or the caller is interrupted
     */
    public static <T> T await(CompletableFuture<T> pending, Instant deadline) throws Exception {
        try {
            return pending.get(remaining(deadline), TimeUnit.MILLISECONDS);
        } finally {
            if (!pending.isDone()) pending.cancel(true);
        }
    }
}
