package de.neitzel.stalwartadminfx;

import de.neitzel.stalwartadminfx.checks.*;
import de.neitzel.stalwartadminfx.checks.mail.*;
import de.neitzel.stalwartadminfx.checks.protocol.*;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/** Resolves explicitly scheduled local catalogs and restricted runtime management credentials. */
final class RunnerTargets {
    /** Configured DNS, listener, TLS and management checks. */
    private final Map<UUID, ProtocolTarget> protocols = new HashMap<>();

    /** Configured end-to-end delivery checks. */
    private final Map<UUID, MailTarget> mail = new HashMap<>();

    /** Management profiles bound to their configured origins. */
    private final Map<UUID, ServerProfile> servers = new HashMap<>();

    /** Runtime environment references for selected management profiles. */
    private final RunnerConfig config;

    /**
     * Loads catalog definitions without attempting a network connection.
     *
     * @param workspace profile directory
     * @param config selected runner
     * @throws IOException for missing, ambiguous or unreadable target metadata
     */
    RunnerTargets(Path workspace, RunnerConfig config) throws IOException {
        this.config = config;
        for (var target : ProtocolTargets.load(workspace)) protocols.put(target.id(), target);
        for (var target : MailTargets.load(workspace)) mail.put(target.id(), target);
        for (var server : new ServerProfiles(workspace).all()) servers.put(server.id(), server);
        for (var schedule : config.schedules())
            if (protocols.containsKey(schedule.profile()) == mail.containsKey(schedule.profile()))
                throw new IOException("Missing or ambiguous runner target");
    }

    /**
     * Starts a fresh probe through the same engine and protocol implementations as the workbench.
     *
     * @param engine owned runner journal
     * @param profile configured target UUID
     * @return terminal completion handle
     * @throws IOException if the initial checkpoint cannot be persisted
     */
    CheckEngine.Handle start(CheckEngine engine, UUID profile) throws IOException {
        var m = mail.get(profile);
        if (m != null)
            return MailChecks.start(
                    engine, m, CheckPlan.Point.RUNNER, CheckPlan.Source.SCHEDULED, System::getenv);
        return engine.start(
                ProtocolChecks.plan(
                        protocols.get(profile), CheckPlan.Point.RUNNER, this::authenticated),
                CheckPlan.Source.SCHEDULED);
    }

    /**
     * Binds the selected management API key to the configured server profile for one observation.
     *
     * @param target authenticated read or server-side direct MX diagnosis
     * @param deadline shared run deadline
     * @return sanitized measurement evidence
     * @throws Exception if session setup or the check cannot finish by the deadline
     */
    private CheckPlan.Observation authenticated(ProtocolTarget target, Instant deadline)
            throws Exception {
        var server = servers.get(target.serverProfile());
        var ref = config.managementCredentials().get(target.serverProfile());
        if (server == null
                || server.method() != ServerProfile.Method.API_KEY
                || ref == null
                || System.getenv(ref) == null)
            return new CheckPlan.Observation(CheckPlan.Finding.NO_MEASUREMENT, "profile");
        var origin = server.origin();
        int port =
                origin.getPort() != -1
                        ? origin.getPort()
                        : "https".equals(origin.getScheme()) ? 443 : 80;
        if (!origin.getHost().equalsIgnoreCase(target.host()) || port != target.port())
            return new CheckPlan.Observation(CheckPlan.Finding.NO_MEASUREMENT, "origin");
        try (var sessions =
                new ProfileSessions(
                        CredentialVault.system(),
                        uri -> {
                            throw new IOException("Interactive authentication unavailable");
                        },
                        () -> {})) {
            ProtocolChecks.await(sessions.connect(server, System.getenv(ref), false), deadline);
            return new SessionProtocolChecks(sessions).measure(target, deadline);
        }
    }
}
