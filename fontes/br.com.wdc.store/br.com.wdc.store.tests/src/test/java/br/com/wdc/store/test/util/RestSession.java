package br.com.wdc.store.test.util;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.framework.api.session.UserSession;

/**
 * A signed-in client of the store's actions: in a {@link TestEnvironment} in REST mode, each action it calls goes over
 * HTTP with the session's access token, renewed when the server refuses it as expired.
 *
 * @param session  the session, to call the actions with
 * @param signedIn what the sign-in answered
 */
public record RestSession(UserSession session, SignedIn signedIn) {

    /** Signs in — the seed's passwords are the logins. */
    public static RestSession signIn(String userName) {
        return signIn(userName, userName);
    }

    /** Signs in with SCRAM-SHA-256: the password does not leave the client. */
    public static RestSession signIn(String userName, String password) {
        var session = new UserSession(TestEnvironment::actions);
        var signedIn = session.signIn(userName, password);
        return new RestSession(session, signedIn);
    }

    /** The session, as the actions take it. */
    public ApiSession api() {
        return session;
    }

    /** The actions, run with the session. */
    public ActionRunner actions() {
        return session.actions();
    }

    /** The id of the user who signed in. */
    public Long userId() {
        return signedIn.user().id();
    }

}
