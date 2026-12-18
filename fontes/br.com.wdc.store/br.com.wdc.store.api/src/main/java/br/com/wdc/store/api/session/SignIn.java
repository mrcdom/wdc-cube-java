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
 * Ends a sign-in with the client's SCRAM proof, and starts a session.
 */
public class SignIn {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SignIn, SignedIn>> RUN = new AtomicReference<>(SignIn::remote);

    @Schema(description = "The answer to the challenge")
    private Credentials credentials;

    /** The answer to the challenge. */
    public SignIn withCredentials(Credentials credentials) {
        this.credentials = credentials;
        return this;
    }

    public Credentials credentials() {
        return credentials;
    }

    @Operation(summary = "Ends a sign-in")
    @Public
    public SignedIn run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static SignedIn remote(SignIn action, ApiSession session) {
        return HttpCall.current().post("/auth/login")
                .body(action.credentials, Credentials.CODEC)
                .errors(SessionError.INVALID_CREDENTIALS, Api.Error.TOO_MANY_REQUESTS)
                .call(session, SignedIn.CODEC);
    }

}
