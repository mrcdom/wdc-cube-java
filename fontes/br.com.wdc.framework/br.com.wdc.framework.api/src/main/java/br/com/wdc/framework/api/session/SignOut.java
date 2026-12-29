package br.com.wdc.framework.api.session;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.JsonRecord;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Ends the session of the refresh token, and the persistent sign-in of the persistent token: a copy of it kept elsewhere
 * signs no one in afterwards.
 */
public final class SignOut implements ApiAction<SignOut.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    private final String refreshToken;
    private final String persistentToken;

    public SignOut() {
        this(null, null);
    }

    private SignOut(String refreshToken, String persistentToken) {
        this.refreshToken = refreshToken;
        this.persistentToken = persistentToken;
    }

    /** The refresh token of the session to end. */
    public SignOut withRefreshToken(String refreshToken) {
        return new SignOut(refreshToken, persistentToken);
    }

    public String refreshToken() {
        return refreshToken;
    }

    /** The persistent token of the sign-in to end, when the client kept one. */
    public SignOut withPersistentToken(String persistentToken) {
        return new SignOut(refreshToken, persistentToken);
    }

    public String persistentToken() {
        return persistentToken;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers: no body.
     *
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ApiTiming timing) {
    }

    /**
     * What a sign-out ends.
     *
     * @param refreshToken    the refresh token of the session
     * @param persistentToken the persistent token of the sign-in, when the client kept one
     */
    @Schema(description = "What a sign-out ends: the session of the refresh token, and the persistent sign-in of the persistent token")
    @JsonRecord
    public record Tokens(
            @Schema(description = "The refresh token of the session") String refreshToken,
            @Schema(description = "The persistent token of the sign-in, when the client kept one") String persistentToken) {

        public static final JsonCodec<Tokens> CODEC = SignOutTokensCodec.INSTANCE;
    }

    /** {@code POST /auth/logout}, public. */
    public static final class Contract extends ActionContract<SignOut, Void, Outcome> {

        private final ActionBody<Tokens> tokens = body(Tokens.CODEC, Tokens.class, "The tokens to end");

        private Contract() {
            super(HttpMethod.POST, "/auth/logout", "session",
                    "Ends a session and the persistent sign-in it came from", ActionAnswer.none());
            describe("Answers the same whether or not the tokens named anything. A persistent token signed out no "
                    + "longer resumes a session, even if a copy of it was kept.");
            markPublic();
        }

        @Override
        protected void write(ActionRequest request, SignOut action) {
            request.setBody(tokens, new Tokens(action.refreshToken(), action.persistentToken()));
        }

        @Override
        protected SignOut read(ActionRequest request) {
            var received = request.body(tokens);
            return new SignOut()
                    .withRefreshToken(received.refreshToken())
                    .withPersistentToken(received.persistentToken());
        }

        @Override
        protected Outcome outcome(ApiReply<Void> reply) {
            return new Outcome(reply.timing());
        }
    }
}
