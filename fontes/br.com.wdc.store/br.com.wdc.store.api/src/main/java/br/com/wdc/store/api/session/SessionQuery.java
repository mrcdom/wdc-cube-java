package br.com.wdc.store.api.session;

import br.com.wdc.store.api.session.SessionStructs.SessionUser;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;

/**
 * The signed-in user, while the session holds; {@code SESSION_EXPIRED} once it ended.
 */
public class SessionQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SessionQuery, Outcome>> RUN = new AtomicReference<>(
            SessionQuery::remote);

    /**
     * What it answers.
     *
     * @param user   the session's user
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(SessionUser user, ApiTiming timing) {
    }

    @Operation(summary = "Reads the signed-in user")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(SessionQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/session")
                .call(session, SessionUser.CODEC);
        return new Outcome(reply.body(), reply.timing());
    }

}
