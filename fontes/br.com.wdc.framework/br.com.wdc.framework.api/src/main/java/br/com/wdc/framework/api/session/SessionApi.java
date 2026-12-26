package br.com.wdc.framework.api.session;

import java.util.List;

import br.com.wdc.framework.api.ActionContract;

/**
 * The actions of signing in and of the session, at their fixed routes: {@code POST /auth/challenge},
 * {@code POST /auth/login}, {@code POST /auth/resume}, {@code POST /auth/refresh}, {@code POST /auth/logout} and
 * {@code GET /session}. An application lists them with its own ({@link #ALL}); {@code framework-auth} implements them
 * on the server, and {@link UserSession} runs them on the client.
 */
public final class SessionApi {

    /** Every action of the subject, in the order an application lists them. */
    public static final List<ActionContract<?, ?, ?>> ALL = List.of(
            SignInChallenge.CONTRACT,
            SignIn.CONTRACT,
            SessionResume.CONTRACT,
            SessionRenew.CONTRACT,
            SignOut.CONTRACT,
            SessionQuery.CONTRACT);

    private SessionApi() {
        // prevent instantiation
    }
}
