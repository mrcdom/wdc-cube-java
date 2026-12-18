package br.com.wdc.store.api.session;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Starts a user's SCRAM-SHA-256 sign-in: a single-use nonce, the salt and the iterations.
 */
public class SignInChallenge {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SignInChallenge, Challenge>> RUN = new AtomicReference<>(
            SignInChallenge::remote);

    @Schema(description = "Who signs in")
    private UserName user;

    /** Who signs in. */
    public SignInChallenge withUser(UserName user) {
        this.user = user;
        return this;
    }

    public UserName user() {
        return user;
    }

    @Operation(summary = "Starts a sign-in")
    @Public
    public Challenge run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Challenge remote(SignInChallenge action, ApiSession session) {
        return HttpCall.current().post("/auth/challenge")
                .body(action.user, UserName.CODEC)
                .errors(Api.Error.TOO_MANY_REQUESTS)
                .call(session, Challenge.CODEC);
    }

}
