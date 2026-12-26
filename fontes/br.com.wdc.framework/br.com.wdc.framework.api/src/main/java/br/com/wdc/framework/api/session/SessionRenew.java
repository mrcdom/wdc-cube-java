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
 * Gives a session a new access token, with its refresh token, and the user as the session holds them now: their roles
 * may have changed since the sign-in.
 */
public final class SessionRenew implements ApiAction<SessionRenew.Outcome> {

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

    private final SessionToken refreshToken;

    public SessionRenew() {
        this(null);
    }

    private SessionRenew(SessionToken refreshToken) {
        this.refreshToken = refreshToken;
    }

    /** The refresh token. */
    public SessionRenew withRefreshToken(SessionToken refreshToken) {
        return new SessionRenew(refreshToken);
    }

    public SessionToken refreshToken() {
        return refreshToken;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code POST /auth/refresh}, public. */
    public static final class Contract extends ActionContract<SessionRenew, SignedIn, Outcome> {

        private final ActionBody<SessionToken> refreshToken = body(SessionToken.CODEC, SessionToken.class,
                "The refresh token");

        private Contract() {
            super(HttpMethod.POST, "/auth/refresh", "session",
                    "Renews a session whose access token expired; the refresh token is replaced",
                    ActionAnswer.of(SignedIn.CODEC, SignedIn.class), SessionStructs.Error.INVALID_CREDENTIALS,
                    Api.Error.TOO_MANY_REQUESTS);
            describe("Answers a new access token and a new refresh token: the one sent stops being accepted. The new "
                    + "session carries the user's roles and login as they are now.");
            markPublic();
            // it gives credentials: a copy is carried out again, never given the first one's tokens
            keepNoAnswer();
        }

        @Override
        protected void write(ActionRequest request, SessionRenew action) {
            request.setBody(refreshToken, action.refreshToken());
        }

        @Override
        protected SessionRenew read(ActionRequest request) {
            return new SessionRenew()
                    .withRefreshToken(request.body(refreshToken));
        }

        @Override
        protected Outcome outcome(ApiReply<SignedIn> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
