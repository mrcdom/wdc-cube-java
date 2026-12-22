package br.com.wdc.store.presentation;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.store.api.session.SignIn.Credentials;
import br.com.wdc.store.api.session.SessionStructs;
import br.com.wdc.store.api.session.SessionRenew;
import br.com.wdc.store.api.session.SessionResume;
import br.com.wdc.store.api.session.SessionStructs.SessionToken;
import br.com.wdc.store.api.session.SessionStructs.SessionUser;
import br.com.wdc.store.api.session.SignIn;
import br.com.wdc.store.api.session.SignInChallenge;
import br.com.wdc.store.api.session.SignOut;
import br.com.wdc.store.api.session.SessionStructs.SignedIn;
import br.com.wdc.store.api.session.SignInChallenge.UserName;

/**
 * The application's session of the store's API: what every action the presenters call goes with. It starts with a
 * sign-in ({@link #signIn}) or with the token a sign-in left to be remembered ({@link #resume}), renews its access
 * token when the server refuses it as expired, and ends with {@link #signOut} (or with its application, {@link #close}).
 * Before it starts and after it ends it has no token, and only the public actions answer.
 */
public final class StoreSession implements ApiSession {

    private static final Log LOG = Log.getLogger(StoreSession.class);

    private final Object renewing = new Object();
    private String accessToken;
    private String refreshToken;
    /** The persistent token the session started with, when the client keeps the user signed in: a sign-out ends it. */
    private String persistentToken;

    @Override
    public synchronized String accessToken() {
        return accessToken;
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
                renewed = new SessionRenew()
                        .withRefreshToken(new SessionToken(refresh))
                        .run(ApiSession.ANONYMOUS)
                        .signedIn();
            } catch (ApiException refusedToo) {
                if (refusedToo.is(SessionStructs.Error.INVALID_CREDENTIALS) || refusedToo.is(Api.Error.SESSION_EXPIRED)) {
                    end(refresh);
                    return false;
                }
                throw refusedToo;
            }
            synchronized (this) {
                if (refresh.equals(refreshToken)) {
                    accessToken = renewed.accessToken();
                    refreshToken = renewed.refreshToken();
                }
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
        var challenge = new SignInChallenge()
                .withUser(new UserName(userName))
                .run(ApiSession.ANONYMOUS)
                .challenge();
        var response = Scram.current().respond(userName, password, challenge.nonce(), challenge.salt(),
                challenge.iterations() == null ? 0 : challenge.iterations());
        var signedIn = new SignIn()
                .withCredentials(new Credentials(userName, response.proof(), challenge.nonce()))
                .run(ApiSession.ANONYMOUS)
                .signedIn();
        if (!response.serverIsAuthentic(signedIn.serverSignature())) {
            quietlySignOut(signedIn.refreshToken(), signedIn.persistentToken());
            throw new IllegalStateException("The server could not prove it holds the user's credentials");
        }
        start(signedIn, signedIn.persistentToken());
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
            signedIn = new SessionResume()
                    .withPersistentToken(new SessionToken(persistentToken))
                    .run(ApiSession.ANONYMOUS)
                    .signedIn();
        } catch (ApiException refused) {
            if (refused.is(SessionStructs.Error.INVALID_CREDENTIALS)) {
                return null;
            }
            throw refused;
        }
        start(signedIn, persistentToken);
        return signedIn.user();
    }

    /**
     * Ends the session, here and on the server, and the persistent sign-in it started with: a copy of its token kept
     * elsewhere signs no one in afterwards. A server that cannot be reached leaves them to expire there.
     */
    public void signOut() {
        String refresh;
        String persistent;
        synchronized (this) {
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
     * session to expire there.
     */
    public void close() {
        String refresh;
        synchronized (this) {
            refresh = refreshToken;
            accessToken = null;
            refreshToken = null;
        }
        if (refresh != null) {
            quietlySignOut(refresh, null);
        }
    }

    // :: Internal

    private synchronized void start(SignedIn signedIn, String persistent) {
        accessToken = signedIn.accessToken();
        refreshToken = signedIn.refreshToken();
        persistentToken = persistent;
    }

    private synchronized void end(String refresh) {
        if (refresh.equals(refreshToken)) {
            accessToken = null;
            refreshToken = null;
        }
    }

    private static void quietlySignOut(String refresh, String persistent) {
        try {
            new SignOut()
                    .withRefreshToken(refresh)
                    .withPersistentToken(persistent)
                    .run(ApiSession.ANONYMOUS);
        } catch (RuntimeException failed) {
            LOG.warn("The session could not be ended on the server: {}", failed.toString());
        }
    }

}
