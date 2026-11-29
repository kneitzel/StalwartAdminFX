package de.neitzel.stalwartadminfx;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import de.neitzel.net.jmap.*;
import de.neitzel.net.stalwart.http.*;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/**
 * Owns one login generation. Only its authenticated identity can publish results to workspace
 * views.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class ProfileSessions implements AutoCloseable {
    /** Opens the platform browser for interactive Stalwart authorization. */
    @FunctionalInterface
    interface Browser {
        /**
         * Launches interactive authorization in the default browser.
         *
         * @param target public authorization URL
         * @throws Exception if the platform cannot open the URL
         */
        void open(URI target) throws Exception;
    }

    /**
     * Immutable account context for session-bound management operations.
     *
     * @param profile origin and configured login method
     * @param session discovered JMAP session associated with the credential
     * @param accountId selected management account ID
     * @param info effective permissions and edition
     * @param schema digest-verified server schema
     * @param scopes known OAuth scopes, empty for API keys
     * @param client authenticated transport owned by this generation
     * @param remembered whether a reusable credential was stored in the OS keyring
     */
    record Context(
            ServerProfile profile,
            JmapSession session,
            String accountId,
            StalwartAccountInfo info,
            StalwartSchema schema,
            Optional<Set<String>> scopes,
            JmapClient client,
            boolean remembered) {
        /**
         * Checks account capability, effective permission and OAuth grant.
         *
         * @param permission required Stalwart permission
         * @return whether the authenticated identity can read the area
         */
        boolean allows(String permission) {
            return StalwartAccessDecision.forRead(
                            session.accounts().get(accountId), scopes, info, permission)
                    == StalwartAccessDecision.AVAILABLE;
        }

        /**
         * Identifies the profile and authenticated account for persistent UI state.
         *
         * @return non-secret namespace distinguishing servers, identities and management accounts
         */
        String namespace() {
            return profile.secretId()
                    + "-"
                    + UUID.nameUUIDFromBytes(
                            (session.username() + "\u0000" + accountId)
                                    .getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Distinguishes a sign-in requirement from transient network failure without exposing server
     * bodies.
     */
    static final class SignInRequired extends IOException {
        /** Java serialization identifier for this authentication failure. */
        private static final long serialVersionUID = 1L;

        /** Creates a credential rejection with a diagnostic safe for local logs. */
        SignInRequired() {
            super("Sign-in required");
        }
    }

    /** A currently authenticated identity lacks permission for a requested server operation. */
    static final class AccessDenied extends IOException {
        /** Java serialization identifier for this permission failure. */
        private static final long serialVersionUID = 1L;

        /** Records authorization failure without retaining the response body or address. */
        AccessDenied() {
            super("Access denied");
        }
    }

    /** Operating-system credential store or an unavailable-backend fallback. */
    private final CredentialVault vault;
    /** Opens the system browser for an OAuth authorization request. */
    private final Browser browser;
    /** Notifies listeners on the calling thread after the authenticated context changes. */
    private final Runnable changed;
    /** Schedules token maintenance and periodic health observations. */
    private final ScheduledExecutorService expiry =
            Executors.newScheduledThreadPool(2, Thread.ofPlatform().daemon().factory());
    /** Login generation that currently owns credentials and transport resources. */
    private Attempt active;
    /** Published authenticated context, or null while disconnected. */
    private Context current;
    /** Whether the session manager has begun permanent shutdown. */
    private boolean closed;

    /**
     * Obtains the currently authenticated session snapshot.
     *
     * @return current snapshot, or null while signed out or changing identity
     */
    synchronized Context current() {
        return current;
    }

    /**
     * Binds passive reads and authenticated SSE to the same verified transport generation.
     * @param owner active authenticated context
     * @return Stalwart 1.2.1 telemetry adapter labelled with its actual endpoint
     * @throws CancellationException when the session was superseded
     */
    synchronized de.neitzel.net.jmap.stalwart.management.StalwartTelemetry telemetry(Context owner) {
        if (owner==null || current!=owner) throw new CancellationException();
        return new de.neitzel.net.jmap.stalwart.management.StalwartTelemetry(owner.client(),owner.session(),
                owner.accountId(),active.http,owner.info(),owner.profile().origin().toString());
    }

    /**
     * Obtains the Stalwart HTTP companion of a still-current authenticated profile.
     * Its lifecycle and authentication remain owned by this session manager.
     * @param owner verified snapshot for an authorized operation
     * @return session-owned server HTTP access
     * @throws CancellationException if the snapshot has been superseded
     */
    synchronized StalwartAccess http(Context owner) {
        if (owner == null || owner != current) throw new CancellationException();
        return active.http;
    }

    /**
     * Replaces ongoing authentication and verifies discovery, permissions and schema
     * asynchronously.
     *
     * @param profile destination and public registration settings
     * @param supplied API key for the current attempt, or null for stored credentials or browser
     *     sign-in
     * @param remember whether to read and persist reusable credentials in the OS keyring
     * @return a verified context, or a failure safe to display without server response bodies
     */
    CompletableFuture<Context> connect(ServerProfile profile, String supplied, boolean remember) {
        Attempt next = new Attempt(profile, remember);
        synchronized (this) {
            if (closed) {
                next.close();
                return CompletableFuture.failedFuture(new CancellationException());
            }
            invalidate();
            active = next;
        }
        changed.run();
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        boolean apiKey = profile.method() == ServerProfile.Method.API_KEY;
                        String credential = apiKey ? supplied : null;
                        if (remember && (credential == null || credential.isBlank()))
                            credential = readVault(profile.secretId());
                        boolean retained = false;
                        if (apiKey) {
                            if (credential == null || credential.isBlank())
                                throw new SignInRequired();
                            next.bearer = credential;
                        } else {
                            if (credential == null || credential.isBlank()) {
                                next.applyTokens(login(next), null);
                            } else {
                                next.applyTokens(
                                        next.http.refresh(profile.clientId(), credential).join(),
                                        credential);
                            }
                            if (remember && next.refreshToken != null) {
                                retained = saveVault(next, next.refreshToken);
                            }
                        }
                        JmapSession session = next.client.discover().join();
                        var info = next.http.account().join();
                        var schema = next.http.schema().join();
                        String id =
                                session.primaryAccounts().get(StalwartAccessDecision.CAPABILITY);
                        if (id == null || !session.accounts().containsKey(id)) {
                            if (next.scopes.isPresent()
                                    && !next.scopes.get().contains(StalwartAccess.FULL_SCOPE)) {
                                throw new IOException("Insufficient scope");
                            }
                            throw new IOException("Missing management account");
                        }
                        requireActive(next);
                        if (remember && apiKey) retained = saveVault(next, credential);
                        synchronized (this) {
                            requireActive(next);
                            current =
                                    new Context(
                                            profile,
                                            session,
                                            id,
                                            info,
                                            schema,
                                            next.scopes,
                                            next.client,
                                            retained);
                            if (next.expiresAt != null) schedule(next);
                            next.health =
                                    expiry.scheduleWithFixedDelay(
                                            () -> {
                                                Context snapshot = current();
                                                if (snapshot != null
                                                        && snapshot.client() == next.client) {
                                                    refreshAccess(snapshot)
                                                            .exceptionally(error -> null)
                                                            .join();
                                                }
                                            },
                                            60,
                                            60,
                                            TimeUnit.SECONDS);
                            changed.run();
                            return current;
                        }
                    } catch (Exception | LinkageError failure) {
                        boolean rejected = authenticationRejected(failure);
                        fail(next, rejected);
                        if (rejected) throw new CompletionException(new SignInRequired());
                        if (failure instanceof CancellationException cancel) throw cancel;
                        throw new CompletionException(
                                new IOException("Unable to open profile session"));
                    }
                },
                Thread::startVirtualThread);
    }

    /**
     * Obtains authorization using one loopback callback bound to this attempt.
     *
     * @param attempt active browser sign-in
     * @return access token and optional refresh token from the server
     * @throws Exception when callback setup, browser launch, authorization or exchange fails
     */
    private StalwartTokens login(Attempt attempt) throws Exception {
        var profile = attempt.profile;
        try (var pending =
                new BrowserLogin(profile.origin(), profile.clientId(), Duration.ofMinutes(3))) {
            synchronized (this) {
                requireActive(attempt);
                attempt.callback = pending;
            }
            browser.open(pending.authorizationUri());
            var grant = pending.result().join();
            requireActive(attempt);
            return attempt.http
                    .exchangeCode(
                            profile.clientId(), grant.redirectUri(), grant.code(), grant.verifier())
                    .join();
        } finally {
            attempt.callback = null;
        }
    }

    /**
     * Executes work for an authenticated identity and discards superseded completions. An HTTP 401
     * ends the owning session. HTTP 403 preserves the session and completes with {@link
     * AccessDenied}.
     *
     * @param <T> decoded result type
     * @param owner verified snapshot used to start this operation
     * @param operation function issuing the asynchronous operation
     * @return future with the current result or a sanitized failure
     */
    <T> CompletableFuture<T> read(
            Context owner, Function<Context, CompletableFuture<T>> operation) {
        Attempt a;
        synchronized (this) {
            if (owner == null || owner != current)
                return CompletableFuture.failedFuture(new CancellationException());
            a = active;
        }
        CompletableFuture<T> request;
        try {
            request = operation.apply(owner);
        } catch (RuntimeException failure) {
            request = CompletableFuture.failedFuture(failure);
        }
        return request.handle(
                (result, error) -> {
                    requireActive(a);
                    if (owner != current()) throw new CancellationException();
                    if (error != null) {
                        if (authenticationRejected(error)) {
                            fail(a, true);
                            throw new CompletionException(new SignInRequired());
                        }
                        if (accessDenied(error)) throw new CompletionException(new AccessDenied());
                        throw new CompletionException(new IOException("Session operation failed"));
                    }
                    return result;
                });
    }

    /**
     * Re-reads effective permissions and invalidates session views if the token has expired.
     *
     * @param owner context to revalidate
     * @return completion after permissions have been published or the server rejected the session
     */
    CompletableFuture<Void> refreshAccess(Context owner) {
        Attempt attempt;
        synchronized (this) {
            if (owner == null || owner != current)
                return CompletableFuture.failedFuture(new CancellationException());
            attempt = active;
        }
        return read(owner, ignored -> attempt.http.account())
                .thenAccept(
                        info -> {
                            synchronized (this) {
                                if (owner != current) throw new CancellationException();
                                if (owner.info().equals(info)) return;
                                current =
                                        new Context(
                                                owner.profile(),
                                                owner.session(),
                                                owner.accountId(),
                                                info,
                                                owner.schema(),
                                                owner.scopes(),
                                                owner.client(),
                                                owner.remembered());
                            }
                            changed.run();
                        });
    }

    /** Invalidates the active identity before closing HTTP exchanges and loopback callbacks. */
    synchronized void logout() {
        invalidate();
        changed.run();
    }

    /**
     * Checks that a pending asynchronous operation still owns the active generation.
     *
     * @param attempt captured connection attempt
     * @throws CancellationException if another login or logout superseded it
     */
    private synchronized void requireActive(Attempt attempt) {
        if (active != attempt) throw new CancellationException();
    }

    /** Detaches the current snapshot and releases only the previous generation’s resources. */
    private synchronized void invalidate() {
        Attempt previous = active;
        active = null;
        current = null;
        if (previous != null) previous.close();
    }

    /**
     * Ends a failed generation and removes an explicitly used, revoked OAuth credential.
     *
     * @param attempt connection reporting failure
     * @param rejected whether the server rejected the credential
     */
    private void fail(Attempt attempt, boolean rejected) {
        synchronized (this) {
            if (active != attempt) return;
            invalidate();
        }
        changed.run();
        if (rejected
                && attempt.usesKeyring
                && attempt.profile.method() == ServerProfile.Method.OAUTH) {
            synchronized (vault) {
                synchronized (this) {
                    if (active != null
                            && active.profile.secretId().equals(attempt.profile.secretId())) return;
                }
                try {
                    vault.remove(attempt.profile.secretId());
                } catch (Exception | LinkageError unavailable) {
                    /* session-only */
                }
            }
        }
    }

    /**
     * Reads reusable credentials for an explicitly opted-in profile.
     *
     * @param id credential namespace
     * @return stored secret, or null if absent or if the OS keyring is unavailable
     */
    private String readVault(String id) {
        synchronized (vault) {
            try {
                return vault.read(id);
            } catch (Exception | LinkageError unavailable) {
                return null;
            }
        }
    }

    /**
     * Persists a reusable credential after checking its owning generation.
     *
     * @param attempt active connection requesting storage
     * @param value API key or rotated refresh token
     * @return whether storage succeeded
     */
    private boolean saveVault(Attempt attempt, String value) {
        synchronized (vault) {
            requireActive(attempt);
            try {
                vault.save(attempt.profile.secretId(), value);
                return true;
            } catch (Exception | LinkageError unavailable) {
                return false;
            }
        }
    }

    /**
     * Recognizes authentication failures from both the Stalwart HTTP and JMAP adapters.
     *
     * @param failure asynchronous operation failure
     * @return whether user authentication is required again
     */
    private static boolean authenticationRejected(Throwable failure) {
        failure = cause(failure);
        return failure instanceof SignInRequired
                || failure instanceof StalwartHttpException http && http.requiresSignIn()
                || failure instanceof JmapHttpException jmap && jmap.status() == 401
                || failure instanceof JmapRequestException problem && problem.status() == 401;
    }

    /**
     * Detects an HTTP permission denial across JMAP, Stalwart HTTP and sanitized session reads.
     *
     * @param failure raw or asynchronously wrapped failure
     * @return true for HTTP 403 or its session-safe representation
     */
    static boolean accessDenied(Throwable failure) {
        var problem = cause(failure);
        return problem instanceof AccessDenied
                || problem instanceof StalwartHttpException http && http.status() == 403
                || problem instanceof JmapHttpException http && http.status() == 403
                || problem instanceof JmapRequestException http && http.status() == 403;
    }

    /**
     * Unwraps Java asynchronous failures for status classification.
     *
     * @param failure throwable supplied by completion or execution
     * @return underlying cause, or the original direct failure
     */
    private static Throwable cause(Throwable failure) {
        while (failure instanceof CompletionException || failure instanceof ExecutionException)
            failure = failure.getCause();
        return failure;
    }

    /**
     * Schedules early OAuth refresh or expiry of a bearer without a refresh token.
     *
     * @param a generation holding the token
     */
    private synchronized void schedule(Attempt a) {
        requireActive(a);
        long remaining =
                Math.max(1, Duration.between(java.time.Instant.now(), a.expiresAt).toMillis());
        if (a.deadline != null) a.deadline.cancel(false);
        var expected = a.expiresAt;
        a.deadline =
                expiry.schedule(
                        () -> {
                            synchronized (this) {
                                if (active != a || !a.expiresAt.equals(expected)) return;
                                invalidate();
                            }
                            changed.run();
                        },
                        remaining,
                        TimeUnit.MILLISECONDS);
        if (a.refreshToken == null) return;
        long delay = Math.max(1, remaining - Math.min(30000, remaining / 5));
        a.timer =
                expiry.schedule(
                        () -> Thread.startVirtualThread(() -> renew(a)),
                        delay,
                        TimeUnit.MILLISECONDS);
    }

    /**
     * Rotates tokens for the current generation or ends its session on expiry.
     *
     * @param a generation associated with the scheduled task
     */
    private void renew(Attempt a) {
        try {
            requireActive(a);
            if (a.refreshToken == null) {
                fail(a, true);
                return;
            }
            var tokens = a.http.refresh(a.profile.clientId(), a.refreshToken).join();
            requireActive(a);
            a.applyTokens(tokens, a.refreshToken);
            Context owner = current();
            if (owner != null && owner.remembered()) saveVault(a, a.refreshToken);
            if (owner == null || !owner.scopes().equals(a.scopes)) {
                fail(a, false);
                return;
            }
            refreshAccess(owner).join();
            schedule(a);
        } catch (RuntimeException failure) {
            fail(a, authenticationRejected(failure));
        }
    }

    /** Shuts down the current generation and its expiry timer. */
    @Override
    public synchronized void close() {
        closed = true;
        invalidate();
        expiry.shutdownNow();
    }

    /** HTTP resources and transient secrets of exactly one connection attempt. */
    private static final class Attempt implements AutoCloseable {
        /** Server profile to which this login generation belongs. */
        final ServerProfile profile;
        /** Whether credential lookup or persistence uses the OS keyring. */
        final boolean usesKeyring;
        /** Stalwart HTTP adapter owned by this login attempt. */
        final StalwartAccess http;
        /** JMAP transport owned by this login attempt. */
        final JmapClient client;
        /** Current authorization credential used by this generation. */
        volatile String bearer;
        /** Renewal credential returned by OAuth, when available. */
        volatile String refreshToken;
        /** Known OAuth scopes, empty for a session without scope information. */
        volatile Optional<Set<String>> scopes = Optional.empty();
        /** Absolute expiry of the current OAuth access token. */
        volatile java.time.Instant expiresAt;
        /** Loopback browser callback to release when the attempt ends. */
        volatile BrowserLogin callback;
        /** Scheduled renewal of the current OAuth credential. */
        ScheduledFuture<?> timer;
        /** Scheduled invalidation when the current credential expires. */
        ScheduledFuture<?> deadline;
        /** Periodic status probe owned by this session. */
        ScheduledFuture<?> health;

        /**
         * Creates origin-scoped HTTP clients with credentials held by this attempt.
         *
         * @param profile selected connection settings
         * @param usesKeyring whether this attempt may access persisted credentials
         */
        Attempt(ServerProfile profile, boolean usesKeyring) {
            this.usesKeyring = usesKeyring;
            this.profile = profile;
            var timeout = Duration.ofSeconds(15);
            http = new StalwartAccess(profile.origin(), timeout, this::authorization);
            client =
                    new JmapClient(
                            profile.origin(),
                            timeout,
                            Map.of(profile.origin(), this::authorization));
        }

        /**
         * Provides the bearer header only to transports configured for this origin.
         *
         * @return authorization header, or null after release
         */
        String authorization() {
            String value = bearer;
            return value == null ? null : "Bearer " + value;
        }

        /**
         * Stores the current access grant in memory and retains a refresh token across non-rotating
         * responses.
         *
         * @param tokens newly issued grant
         * @param previous preceding refresh token, or null after initial interactive authorization
         */
        void applyTokens(StalwartTokens tokens, String previous) {
            bearer = tokens.accessToken();
            String rotated = tokens.refreshToken();
            refreshToken = rotated == null || rotated.isBlank() ? previous : rotated;
            scopes = Optional.of(tokens.scopes());
            expiresAt = java.time.Instant.now().plusSeconds(tokens.expiresIn());
        }

        /**
         * Clears transient credentials, cancels scheduled work and releases the callback and
         * transports.
         */
        @Override
        public void close() {
            bearer = null;
            refreshToken = null;
            if (timer != null) timer.cancel(false);
            if (deadline != null) deadline.cancel(false);
            if (health != null) health.cancel(false);
            BrowserLogin pending = callback;
            if (pending != null) Thread.startVirtualThread(pending::close);
            Thread.startVirtualThread(
                    () -> {
                        http.close();
                        client.close();
                    });
        }
    }
}
