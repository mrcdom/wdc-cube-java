package br.com.wdc.framework.api.session;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.framework.api.session.SignIn.Credentials;
import br.com.wdc.framework.api.session.SessionStructs.SessionToken;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.framework.api.session.SignInChallenge.UserName;

/**
 * The application's session of its API: what every action the presenters call goes with, through its
 * {@link #actions()}. It starts with a sign-in ({@link #signIn}) or with the token a sign-in left to be remembered
 * ({@link #resume}), renews its access token when the server refuses it as expired — and tells its application the
 * user the renewal answered, whose roles may have changed —, and ends with {@link #signOut} (or with its application,
 * {@link #close}). Before it starts and after it ends it has no token, and only the public actions answer.
 */
public final class UserSession implements ApiSession {

    private static final Log LOG = Log.getLogger(UserSession.class);

    private static final String RELEASED = "The application was released: the session was not started";

    private final Object renewing = new Object();
    private final ActionRunner actions;
    private volatile Consumer<SessionUser> onRenewed = user -> {
    };
    private String accessToken;
    private String refreshToken;
    /** The persistent token the session started with, when the client keeps the user signed in: a sign-out ends it. */
    private String persistentToken;
    /** Set once the application ended: a sign-in that finishes later is ended at once, and none signs out the user. */
    private boolean closed;

    /**
     * @param actionsOf what makes the runner of the application's actions for this session: in the server's process,
     *                  or over REST
     */
    public UserSession(Function<ApiSession, ActionRunner> actionsOf) {
        this.actions = Objects.requireNonNull(actionsOf.apply(this), "actions");
    }

    /** What runs the application's actions, with this session. */
    public ActionRunner actions() {
        return actions;
    }

    /** What is told the user a renewal answered: the application applies the roles they hold now. */
    public void onRenewed(Consumer<SessionUser> listener) {
        this.onRenewed = listener == null ? user -> {
        } : listener;
    }

    @Override
    public synchronized String accessToken() {
        return accessToken;
    }

    /** Whether its application ended ({@link #close}): from then on the session neither starts nor signs out. */
    public synchronized boolean isClosed() {
        return closed;
    }

    /** Whether the session started and has not ended. */
    public synchronized boolean isOpen() {
        return refreshToken != null;
    }

    /**
     * Renews the access token with the refresh token. One renewal at a time: calls refused together with the same token
     * wait for the first, and find the new token — none renews again with the refresh token it spent.
     */
    @Override
    public boolean renew(String refused) {
        synchronized (renewing) {
            String refresh;
            synchronized (this) {
                if (accessToken != null && !accessToken.equals(refused)) {
                    return true; // another call renewed it already
                }
                refresh = refreshToken;
            }
            if (refresh == null) {
                return false;
            }
            SignedIn renewed;
            try {
                renewed = actions.run(new SessionRenew()
                        .withRefreshToken(new SessionToken(refresh)))
                        .signedIn();
            } catch (ApiException refusedToo) {
                if (refusedToo.is(SessionStructs.Error.INVALID_CREDENTIALS) || refusedToo.is(Api.Error.SESSION_EXPIRED)) {
                    end(refresh);
                    return false;
                }
                throw refusedToo;
            }
            boolean applied;
            synchronized (this) {
                applied = refresh.equals(refreshToken);
                if (applied) {
                    accessToken = renewed.accessToken();
                    refreshToken = renewed.refreshToken();
                }
            }
            if (applied && renewed.user() != null) {
                onRenewed.accept(renewed.user());
            }
            return true;
        }
    }

    /**
     * Signs {@code userName} in with SCRAM-SHA-256: the password never leaves this process, and the server must prove
     * it holds the user's verifier.
     *
     * @return the session's start, with the user and the token that remembers the sign-in
     * @throws ApiException {@link SessionStructs.Error#INVALID_CREDENTIALS} when the user or the password is wrong;
     *                      {@link Api.Error#TOO_MANY_REQUESTS} when the user failed too often and must wait
     * @throws IllegalStateException when the server could not prove it holds the user's credentials
     */
    public SignedIn signIn(String userName, String password) {
        var challenge = actions.run(new SignInChallenge()
                .withUser(new UserName(userName)))
                .challenge();
        var response = Scram.current().respond(userName, password, challenge.nonce(), challenge.salt(),
                challenge.iterations() == null ? 0 : challenge.iterations());
        var signedIn = actions.run(new SignIn()
                .withCredentials(new Credentials(userName, response.proof(), challenge.nonce())))
                .signedIn();
        if (!response.serverIsAuthentic(signedIn.serverSignature())) {
            quietlySignOut(signedIn.refreshToken(), signedIn.persistentToken());
            throw new IllegalStateException("The server could not prove it holds the user's credentials");
        }
        if (!start(signedIn, signedIn.persistentToken())) {
            // no client is left to keep its persistent token: it goes with the session
            quietlySignOut(signedIn.refreshToken(), signedIn.persistentToken());
            throw new IllegalStateException(RELEASED);
        }
        return signedIn;
    }

    /**
     * Starts the session with the token a sign-in left to be remembered.
     *
     * @return the user; {@code null} when the token is no longer good
     */
    public SessionUser resume(String persistentToken) {
        SignedIn signedIn;
        try {
            signedIn = actions.run(new SessionResume()
                    .withPersistentToken(new SessionToken(persistentToken)))
                    .signedIn();
        } catch (ApiException refused) {
            if (refused.is(SessionStructs.Error.INVALID_CREDENTIALS)) {
                return null;
            }
            throw refused;
        }
        if (!start(signedIn, persistentToken)) {
            // the client still keeps its token: only the session ends
            quietlySignOut(signedIn.refreshToken(), null);
            throw new IllegalStateException(RELEASED);
        }
        return signedIn.user();
    }

    /**
     * Ends the session, here and on the server, and the persistent sign-in it started with: a copy of its token kept
     * elsewhere signs no one in afterwards. A server that cannot be reached leaves them to expire there. Once its
     * application ended it does nothing: the persistent sign-in stays for the client that keeps it.
     */
    public void signOut() {
        String refresh;
        String persistent;
        synchronized (this) {
            if (closed) {
                return;
            }
            refresh = refreshToken;
            persistent = persistentToken;
            accessToken = null;
            refreshToken = null;
            persistentToken = null;
        }
        if (refresh != null || persistent != null) {
            quietlySignOut(refresh, persistent);
        }
    }

    /**
     * Ends the session, here and on the server, when its application ends; the persistent sign-in it started with
     * stays, for the client that keeps its token to sign in with it again. A server that cannot be reached leaves the
     * session to expire there. A sign-in still on its way when the application ends is ended when it comes.
     */
    public void close() {
        String refresh;
        synchronized (this) {
            closed = true;
            refresh = refreshToken;
            accessToken = null;
            refreshToken = null;
            persistentToken = null;
        }
        if (refresh != null) {
            quietlySignOut(refresh, null);
        }
    }

    /**
     * Ends on the server the persistent sign-in of {@code persistentToken}, which a sign-in made after its application
     * ended and no client keeps: whether the session is closed or not. A server that cannot be reached leaves it to
     * expire there.
     */
    public void endPersistentSignIn(String persistentToken) {
        if (persistentToken != null) {
            quietlySignOut(null, persistentToken);
        }
    }

    // :: Internal

    /** Starts the session; {@code false}, starting nothing, once its application ended. */
    private synchronized boolean start(SignedIn signedIn, String persistent) {
        if (closed) {
            return false;
        }
        accessToken = signedIn.accessToken();
        refreshToken = signedIn.refreshToken();
        persistentToken = persistent;
        return true;
    }

    private synchronized void end(String refresh) {
        if (refresh.equals(refreshToken)) {
            accessToken = null;
            refreshToken = null;
        }
    }

    private void quietlySignOut(String refresh, String persistent) {
        try {
            actions.run(new SignOut()
                    .withRefreshToken(refresh)
                    .withPersistentToken(persistent));
        } catch (RuntimeException failed) {
            LOG.warn("The session could not be ended on the server: {}", failed.toString());
        }
    }

}
