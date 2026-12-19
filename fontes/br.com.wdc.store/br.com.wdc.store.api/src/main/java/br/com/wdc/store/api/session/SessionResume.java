package br.com.wdc.store.api.session;

import br.com.wdc.store.api.session.SessionStructs.SignedIn;
import br.com.wdc.store.api.session.SessionStructs.SessionToken;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Starts a session with the persistent token of an earlier sign-in (remember me).
 */
public class SessionResume {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SessionResume, Outcome>> RUN = new AtomicReference<>(
            SessionResume::remote);

    /**
     * What it answers.
     *
     * @param signedIn the session, with its new tokens
     * @param timing   how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(SignedIn signedIn, ApiTiming timing) {
    }

    @Schema(description = "The persistent token")
    private SessionToken persistentToken;

    /** The persistent token. */
    public SessionResume withPersistentToken(SessionToken persistentToken) {
        this.persistentToken = persistentToken;
        return this;
    }

    public SessionToken persistentToken() {
        return persistentToken;
    }

    @Operation(summary = "Starts a session again")
    @Public
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(SessionResume action, ApiSession session) {
        var reply = HttpCall.current().post("/auth/resume")
                .body(action.persistentToken, SessionToken.CODEC)
                .errors(SessionStructs.Error.INVALID_CREDENTIALS, Api.Error.TOO_MANY_REQUESTS)
                .call(session, SignedIn.CODEC);
        return new Outcome(reply.body(), reply.timing());
    }

}
