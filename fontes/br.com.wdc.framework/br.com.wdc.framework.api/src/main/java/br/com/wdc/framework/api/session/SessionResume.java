package br.com.wdc.framework.api.session;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.session.SessionStructs.SessionToken;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;

/**
 * Starts a session with the persistent token of an earlier sign-in (remember me).
 */
public final class SessionResume implements ApiAction<SessionResume.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param signedIn the session, with its new tokens
     * @param timing   how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(SignedIn signedIn, ApiTiming timing) {
    }

    private final SessionToken persistentToken;

    public SessionResume() {
        this(null);
    }

    private SessionResume(SessionToken persistentToken) {
        this.persistentToken = persistentToken;
    }

    /** The persistent token. */
    public SessionResume withPersistentToken(SessionToken persistentToken) {
        return new SessionResume(persistentToken);
    }

    public SessionToken persistentToken() {
        return persistentToken;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code POST /auth/resume}, public. */
    public static final class Contract extends ActionContract<SessionResume, SignedIn, Outcome> {

        private final ActionBody<SessionToken> persistentToken = body(SessionToken.CODEC, SessionToken.class,
                "The persistent token");

        private Contract() {
            super(HttpMethod.POST, "/auth/resume", "session",
                    "Opens a new session with the persistent token of an earlier sign-in",
                    ActionAnswer.of(SignedIn.CODEC, SignedIn.class), SessionStructs.Error.INVALID_CREDENTIALS,
                    Api.Error.TOO_MANY_REQUESTS);
            describe("The persistent token lasts 30 days, and stops being accepted when the user's password, login or "
                    + "roles change.");
            markPublic();
            // it gives credentials: a copy is carried out again, never given the first one's tokens
            keepNoAnswer();
        }

        @Override
        protected void write(ActionRequest request, SessionResume action) {
            request.setBody(persistentToken, action.persistentToken());
        }

        @Override
        protected SessionResume read(ActionRequest request) {
            return new SessionResume()
                    .withPersistentToken(request.body(persistentToken));
        }

        @Override
        protected Outcome outcome(ApiReply<SignedIn> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
