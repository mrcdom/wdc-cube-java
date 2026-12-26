package br.com.wdc.framework.api.session;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;

/**
 * The signed-in user, while the session holds; {@code SESSION_EXPIRED} once it ended.
 */
public final class SessionQuery implements ApiAction<SessionQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param user   the session's user
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(SessionUser user, ApiTiming timing) {
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code GET /session}. */
    public static final class Contract extends ActionContract<SessionQuery, SessionUser, Outcome> {

        private Contract() {
            super(HttpMethod.GET, "/session", "session", "Who the caller's session is for",
                    ActionAnswer.of(SessionUser.CODEC, SessionUser.class));
        }

        @Override
        protected void write(ActionRequest request, SessionQuery action) {
            // it sends nothing: the session says who
        }

        @Override
        protected SessionQuery read(ActionRequest request) {
            return new SessionQuery();
        }

        @Override
        protected Outcome outcome(ApiReply<SessionUser> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
