package de.neitzel.stalwartadminfx;

import com.google.gson.Gson;
import de.neitzel.stalwartadminfx.checks.protocol.*;
import de.neitzel.stalwartadminfx.checks.mail.*;
import de.neitzel.stalwartadminfx.checks.CheckEngine;
import de.neitzel.stalwartadminfx.checks.CheckPlan;
import de.neitzel.stalwartadminfx.checks.CheckRun;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns configured local profiles and serializes journal commands away from the JavaFX thread. */
final class CheckSession {
    /** Stable identifier of the built-in local filesystem check profile. */
    static final UUID LOCAL = UUID.fromString("c53348c4-1d3d-487d-b764-fa09b30f80e2");

    /**
     * Selectable profile for a configured measurement or a historical result.
     * @param id stable profile identifier
     * @param name operator-assigned label, or null to display the target alias
     * @param target public alias written in checkpoints
     * @param directory local measurement directory, or null for network and history-only targets
     * @param protocol configured network target or null
     * @param mail configured delivery target or null
     */
    record Profile(UUID id, String name, String target, Path directory, ProtocolTarget protocol, MailTarget mail) {
        /**
         * Creates the original filesystem or history-only selection.
         * @param id stable selection UUID
         * @param name operator-supplied display name or null
         * @param target public target alias
         * @param directory local probe directory or null for history only
         */
        Profile(UUID id,String name,String target,Path directory) { this(id,name,target,directory,null,null); }
        /** Checks whether the selection can run a local or network measurement.
         * @return true for an available filesystem, protocol or mail target */
        boolean runnable() { return directory != null || protocol != null || mail != null; }
    }

    /**
     * One consistent view of the profile list and the selected profile's saved state.
     * @param profiles selectable profiles in display order
     * @param runs retained runs of the selected profile
     * @param days its confirmed retention setting
     * @param runnerUnavailable whether the separate scheduled-run history could not be read
     */
    record History(List<Profile> profiles, List<CheckRun> runs, int days, boolean runnerUnavailable) { }

    /**
     * On-disk configuration for one additional local probe profile.
     * @param id stable profile identity
     * @param name operator-assigned display name
     * @param target public alias recorded in history
     * @param directory filesystem probe location resolved against the workspace
     */
    private record Configuration(UUID id, String name, String target, String directory) { }

    /** Authenticated adapter for measurements that use the active profile. */
    private final ProtocolChecks.Service service;
    /** Root directory for profile configuration and relative target paths. */
    private final Path workspace;
    /** Journal directory owned by the desktop check engine. */
    private final Path directory;
    /** Serializes history reads and writes away from the JavaFX thread. */
    private final ExecutorService commands = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    /** Lazily loaded profiles indexed by stable identifier. */
    private Map<UUID, Profile> configured;
    /** Engine holding the journal lock once a command requires it. */
    private CheckEngine engine;
    /** Shared completion for callers awaiting shutdown. */
    private CompletionStage<Void> closing;

    /**
     * Prepares the diagnostic service for lazy initialization.
     * @param workspace directory containing profile configuration and journal
     */
    CheckSession(Path workspace) { this(workspace,null); }

    /**
     * Prepares the workspace journal with its authenticated runtime adapter.
     * @param workspace workspace directory
     * @param service provider of authenticated protocol observations or null for anonymous checks
     */
    CheckSession(Path workspace, ProtocolChecks.Service service) {
        this.service=service;
        this.workspace = workspace;
        directory = workspace.resolve("checks");
    }

    /**
     * Loads configured targets once for this workspace.
     * @return insertion-ordered profiles keyed by stable identity
     * @throws IOException if the profile file cannot be read or contains invalid configuration
     */
    private Map<UUID, Profile> configured() throws IOException {
        if (configured != null) return configured;
        var loaded = new LinkedHashMap<UUID, Profile>();
        loaded.put(LOCAL, new Profile(LOCAL, null, "workspace", workspace));
        String json;
        try { json = Files.readString(workspace.resolve("check-profiles.json")); }
        catch (NoSuchFileException absent) { json = "[]"; }
        try {
            for (var item : Arrays.asList(new Gson().fromJson(json, Configuration[].class))) {
                Objects.requireNonNull(item.id());
                if (item.name().isBlank() || !item.target().matches("[a-z][a-z0-9-]{0,63}") || item.directory().isBlank()) {
                    throw new IllegalArgumentException("Empty name or invalid target");
                }
                var profile = new Profile(item.id(), item.name(), item.target(), workspace.resolve(item.directory()).normalize());
                if (loaded.putIfAbsent(item.id(), profile) != null) throw new IllegalArgumentException("Duplicate profile");
            }
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid check-profiles.json", invalid);
        }
        for(var target:ProtocolTargets.load(workspace)) {
            var profile=new Profile(target.id(),target.name(),target.alias(),null,target,null);
            if(loaded.putIfAbsent(target.id(),profile)!=null) throw new IOException("Duplicate target ID");
        }
        for (var target:MailTargets.load(workspace)) {
            var profile=new Profile(target.id(),target.name(),target.alias(),null,null,target);
            if(loaded.putIfAbsent(target.id(),profile)!=null) throw new IOException("Duplicate target ID");
        }
        configured = loaded;
        return configured;
    }

    /**
     * Initializes an exclusively owned journal on the command thread.
     * @return workspace engine
     * @throws IOException if the journal is unavailable
     */
    private CheckEngine engine() throws IOException {
        if (engine == null) engine = new CheckEngine(directory, Clock.systemUTC());
        return engine;
    }

    /**
     * Finds configured checks for a confirmed domain. Account-bound protocol targets also
     * require the originating server profile. Mail checks use the recipient's envelope domain.
     * @param owner originating server profile ID
     * @param domain recipient domain or verified directory domain
     * @return matching configured profiles in display order
     */
    CompletionStage<List<Profile>> forDomain(UUID owner, String domain) {
        return submit(() -> configured().values().stream()
                .filter(profile -> relatesTo(profile, owner, domain)).toList());
    }

    /**
     * Matches a single configured measurement without making a connection or inspecting history.
     * @param profile current check configuration
     * @param owner originating server profile
     * @param domain exact DNS domain of the directory object or queue recipient
     * @return whether the operator may inspect this measurement for the domain
     */
    static boolean relatesTo(Profile profile, UUID owner, String domain) {
        String expected = normalized(domain);
        if (expected.isEmpty()) return false;
        if (profile.mail() != null) {
            return expected.equals(normalized(recipientDomain(profile.mail().recipient().address())));
        }
        var target = profile.protocol();
        if (target == null || target.serverProfile() != null && !owner.equals(target.serverProfile())) return false;
        if (target.method() == ProtocolTarget.Method.MX_DELIVERY)
            return expected.equals(normalized(recipientDomain(target.recipient())));
        String host = normalized(target.host());
        return switch (target.method()) {
            case DNS_DMARC -> host.equals("_dmarc." + expected);
            case DNS_DKIM -> host.endsWith("._domainkey." + expected);
            default -> host.equals(expected);
        };
    }

    /**
     * Extracts the domain of one envelope address from a previously selected row.
     * @param address recipient address or null if missing
     * @return domain or an empty string for an incomplete address
     */
    static String recipientDomain(String address) {
        int at = address == null ? -1 : address.lastIndexOf('@');
        return at < 1 ? "" : address.substring(at + 1);
    }

    /**
     * Compares absolute and relative DNS names case-insensitively and accepts internationalized domains.
     * @param name DNS name
     * @return canonical ASCII representation or an empty string for malformed input
     */
    private static String normalized(String name) {
        if (name == null || name.isEmpty()) return "";
        String bare = name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
        try {
            return java.net.IDN.toASCII(bare).toLowerCase(java.util.Locale.ROOT);
        } catch (IllegalArgumentException invalid) {
            return "";
        }
    }

    /**
     * Reads retained runs for a selected profile without creating a journal for an unused workspace.
     * @param profile selected profile ID
     * @return all selectable profiles, matching runs and confirmed policy
     */
    CompletionStage<History> read(UUID profile) {
        return submit(() -> {
            var profiles = new LinkedHashMap<>(configured());
            var all = new java.util.ArrayList<CheckRun>();
            boolean runnerUnavailable = false;
            try { all.addAll(CheckEngine.snapshot(workspace.resolve("runner/checks"))); }
            catch (IOException unavailable) { runnerUnavailable = true; }
            var active = engine == null && Files.notExists(directory.resolve("history.json")) ? null : engine();
            if (active!=null) all.addAll(active.history());
            all.sort(java.util.Comparator.comparingLong(CheckRun::started).reversed().thenComparing(CheckRun::id));
            for (var run : all) {
                profiles.putIfAbsent(run.profile(), new Profile(run.profile(), null, run.target(), null));
            }
            return new History(List.copyOf(profiles.values()), all.stream().filter(run -> run.profile().equals(profile)).toList(),
                    active==null?30:active.retentionDays(profile),runnerUnavailable);
        });
    }

    /**
     * Checks readability and a disposable UTF-8 round trip at the configured measurement target.
     * @param id selected profile, which must have a current plan
     * @return pending run handle or initialization failure
     */
    CompletionStage<CheckEngine.Handle> start(UUID id) {
        return submit(() -> {
            var profile = configured().get(id);
            if (profile == null) throw new IllegalArgumentException("No configured probe profile");
            if (profile.mail()!=null) return MailChecks.start(engine(),profile.mail(),CheckPlan.Point.DESKTOP,CheckPlan.Source.MANUAL,System::getenv);
            if (profile.protocol()!=null) return engine().start(ProtocolChecks.plan(profile.protocol(),CheckPlan.Point.DESKTOP,service),CheckPlan.Source.MANUAL);
            Path target = profile.directory();
            var read = new CheckPlan.Step("store-read", CheckPlan.Point.DESKTOP, deadline ->
                    Files.isDirectory(target) && Files.isReadable(target) ? CheckPlan.Finding.SUCCESS : CheckPlan.Finding.FAILED);
            var write = new CheckPlan.Step("store-write", CheckPlan.Point.DESKTOP, deadline -> {
                Path probe = Files.createTempFile(target, "check-", ".tmp");
                try {
                    Files.writeString(probe, "StalwartAdminFX");
                    return Files.readString(probe).equals("StalwartAdminFX")
                            ? CheckPlan.Finding.SUCCESS : CheckPlan.Finding.FAILED;
                } finally { Files.deleteIfExists(probe); }
            });
            var plan = new CheckPlan(id, profile.target(), Duration.ofSeconds(10), List.of(read, write));
            return engine().start(plan, CheckPlan.Source.MANUAL);
        });
    }

    /**
     * Adds or edits one configured protocol endpoint on the journal command thread.
     * @param target validated non-secret settings for the selected diagnostic
     * @return completion after the on-disk catalog is replaced
     */
    CompletionStage<Void> save(ProtocolTarget target) {
        return submit(() -> {
            var existing=configured().get(target.id());
            if(existing!=null && existing.protocol()==null) throw new IllegalArgumentException("Target ID already used");
            var records=new java.util.ArrayList<>(ProtocolTargets.load(workspace));
            records.removeIf(value->value.id().equals(target.id()));
            records.add(target);
            ProtocolTargets.save(workspace,records);
            configured=null;
            return null;
        });
    }

    /**
     * Persists a configured end-to-end mail route for manual and scheduled use.
     * @param target validated sender and receiver settings without secrets
     * @return completion after the editor's changes are durable
     */
    CompletionStage<Void> save(MailTarget target) {
        return submit(()->{
            var existing=configured().get(target.id());
            if(existing!=null && existing.mail()==null) throw new IllegalArgumentException("Target ID already used");
            var targets=new java.util.ArrayList<>(MailTargets.load(workspace));
            targets.removeIf(value->value.id().equals(target.id()));
            targets.add(target);
            MailTargets.save(workspace,targets);
            configured=null;
            return null;
        });
    }

    /**
     * Requests interruption of the run selected in the tool window.
     * @param id run identifier
     * @return whether cancellation newly took effect
     */
    CompletionStage<Boolean> cancel(UUID id) { return submit(() -> engine().cancel(id)); }

    /**
     * Persists the selected profile's retention policy and applies it to existing results.
     * @param profile selected profile identity
     * @param days whole days of retained history
     * @return completion after persistence
     */
    CompletionStage<Void> retain(UUID profile, int days) {
        return submit(() -> {
            engine().setRetentionDays(profile, days);
            return null;
        });
    }

    /**
     * Queues a command on the journal owner.
     * @param command operation executed off the FX thread
     * @param <T> result type
     * @return completion with result or underlying failure
     */
    private synchronized <T> CompletionStage<T> submit(Callable<T> command) {
        if (closing != null) return CompletableFuture.failedFuture(new IllegalStateException("Check session closed"));
        var result = new CompletableFuture<T>();
        commands.execute(() -> {
            try { result.complete(command.call()); }
            catch (Exception failure) { result.completeExceptionally(failure); }
        });
        return result;
    }

    /**
     * Cancels measurements and releases the history before another workspace can reopen it.
     * @return completion after the worker has released the journal, or a retryable save failure
     */
    synchronized CompletionStage<Void> close() {
        if (closing != null) return closing;
        var completion = new CompletableFuture<Void>();
        closing = completion;
        commands.execute(() -> {
            try {
                if (engine != null) engine.close();
                commands.shutdown();
                completion.complete(null);
            } catch (Exception failure) {
                synchronized (this) { closing = null; }
                completion.completeExceptionally(failure);
            }
        });
        return completion;
    }
}
