package br.com.wdc.store.api.session;

import br.com.wdc.store.api.session.SessionStructs.SessionToken;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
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
    public static final AtomicReference<ApiRun<SignOut, Void>> RUN = new AtomicReference<>(SignOut::remote);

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
    public Void run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Void remote(SignOut action, ApiSession session) {
        return HttpCall.current().post("/auth/logout")
                .body(action.refreshToken, SessionToken.CODEC)
                .call(session, Codecs.VOID);
    }

}
