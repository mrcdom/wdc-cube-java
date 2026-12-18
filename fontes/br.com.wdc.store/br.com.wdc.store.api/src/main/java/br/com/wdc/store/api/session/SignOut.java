package br.com.wdc.store.api.session;

import br.com.wdc.store.api.session.SessionStructs.SessionToken;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Ends the session of the refresh token.
 */
public class SignOut {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SignOut, Outcome>> RUN = new AtomicReference<>(SignOut::remote);

    /**
     * What it answers: no body.
     *
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ApiTiming timing) {
    }

    @Schema(description = "The refresh token")
    private SessionToken refreshToken;

    /** The refresh token. */
    public SignOut withRefreshToken(SessionToken refreshToken) {
        this.refreshToken = refreshToken;
        return this;
    }

    public SessionToken refreshToken() {
        return refreshToken;
    }

    @Operation(summary = "Ends a session")
    @Public
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(SignOut action, ApiSession session) {
        var reply = HttpCall.current().post("/auth/logout")
                .body(action.refreshToken, SessionToken.CODEC)
                .call(session, Codecs.VOID);
        return new Outcome(reply.timing());
    }

}
