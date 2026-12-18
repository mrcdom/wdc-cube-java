package br.com.wdc.store.api.session;

import br.com.wdc.store.api.session.SessionStructs.SessionUser;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;

/**
 * The signed-in user, while the session holds; {@code SESSION_EXPIRED} once it ended.
 */
public class SessionQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SessionQuery, SessionUser>> RUN = new AtomicReference<>(
            SessionQuery::remote);

    @Operation(summary = "Reads the signed-in user")
    public SessionUser run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static SessionUser remote(SessionQuery action, ApiSession session) {
        return HttpCall.current().get("/session")
                .call(session, SessionUser.CODEC);
    }

}
