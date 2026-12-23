package br.com.wdc.framework.domain.security;

import br.com.wdc.framework.api.security.Scram;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Signs users in and keeps their sessions, on the server: the sign-in actions' implementations reach it, and a client
 * signs in through those actions.
 * <p>
 * The sign-in is a SCRAM-SHA-256 exchange ({@link Scram}): {@link #challenge(String)} gives a single-use nonce and the
 * parameters of the user's verifier, the client answers with its proof ({@link #login}), and the server proves back,
 * with its signature, that it holds the verifier.
 */
public interface AuthenticationService {

    AtomicReference<AuthenticationService> BEAN = new AtomicReference<>();

    /** Starts {@code userName}'s sign-in: a single-use nonce and the parameters of the user's verifier. */
    ChallengeResult challenge(String userName);

    /**
     * Ends the sign-in.
     *
     * @param userName user name the challenge was made for
     * @param proof    the client's SCRAM proof (Base64), {@link Scram.ClientResponse#proof()}
     * @param nonce    nonce of the {@link #challenge(String)} made for {@code userName}
     * @param persistent whether the client keeps the user signed in: the answer then carries a persistent token, made
     *                   for what the user was when the proof was checked
     * @return result with the user, the tokens, their expiry, the server signature and the persistent token, if asked;
     *         {@code null} when the proof is wrong, the nonce is unknown, expired or someone else's, or the user does
     *         not exist — the same answer for all
     * @throws br.com.wdc.framework.domain.exception.TooManyRequestsException when the user failed too often and must
     *                                                                       wait, with the seconds to wait
     */
    AuthResult login(String userName, String proof, String nonce, boolean persistent);

    /**
     * Renews the access token using the refresh token.
     *
     * @return result with new tokens, or null if the refresh token is invalid
     */
    AuthResult refresh(String refreshToken);

    /**
     * Ends the session of the refresh token, and the persistent sign-in of the persistent token: a copy of it kept
     * elsewhere signs no one in afterwards. Either may be {@code null}.
     */
    void logout(String refreshToken, String persistentToken);

    /**
     * Ends every session of the user — on every instance —, and every persistent sign-in, so that no token decides with
     * what the user no longer is:
     * called when the user's login, password or roles change, or the user is deleted. A service that keeps no sessions
     * of its own (a client's) has none to end.
     */
    default void endSessionsOf(Long userId) {
        // no sessions kept here
    }

    /**
     * What the user's sessions stand on now — the login, the roles and the password's verifier — as one value, which
     * changes when any of them does (a password written again gets a new salt). It never leaves the server: a persistent
     * sign-in keeps the one the user had when the sign-in was proved, and signs in only while the user is still that.
     * {@code null} when there is no such user, or the service cannot tell (a client's).
     */
    default String userStamp(Long userId) {
        return null;
    }

    /**
     * Validates a JWT and returns the session's {@link SecurityContext}.
     *
     * @return security context, or null if the token is invalid/expired
     */
    SecurityContext resolveToken(String jwtToken);

    /**
     * Signs the user in again with the persistent token a sign-in gave: a new session, while the token was given, has
     * not expired or been ended, and the user is still what it was when it was given. A token refused for that is
     * forgotten.
     *
     * @return result with tokens and a session, without a server signature nor a new persistent token; {@code null}
     *         when the token signs no one in
     */
    AuthResult loginWithPersistentToken(String persistentToken);

}
