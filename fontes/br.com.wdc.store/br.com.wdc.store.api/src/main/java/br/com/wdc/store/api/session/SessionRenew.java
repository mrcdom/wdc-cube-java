package br.com.wdc.store.api.session;

import br.com.wdc.store.api.session.SessionStructs.SignedIn;
import br.com.wdc.store.api.session.SessionStructs.SessionToken;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Gives a session a new access token, with its refresh token.
 */
public class SessionRenew {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SessionRenew, SignedIn>> RUN = new AtomicReference<>(
            SessionRenew::remote);

    @Schema(description = "The refresh token")
    private SessionToken refreshToken;

    /** The refresh token. */
    public SessionRenew withRefreshToken(SessionToken refreshToken) {
        this.refreshToken = refreshToken;
        return this;
    }

    public SessionToken refreshToken() {
        return refreshToken;
    }

    @Operation(summary = "Renews the access token")
    @Public
    public SignedIn run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static SignedIn remote(SessionRenew action, ApiSession session) {
        return HttpCall.current().post("/auth/refresh")
                .body(action.refreshToken, SessionToken.CODEC)
                .errors(SessionStructs.Error.INVALID_CREDENTIALS, Api.Error.TOO_MANY_REQUESTS)
                .call(session, SignedIn.CODEC);
    }

}
