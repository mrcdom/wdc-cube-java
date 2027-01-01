package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.session.SessionQuery;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;

/** The user of the session; a session whose user is gone is over. */
public final class SessionQueryImpl implements ApiCall<SessionQuery, SessionUser> {

    private final ApiContext context;

    SessionQueryImpl(ApiContext context) {
        this.context = context;
    }

    @Override
    public SessionUser run(SessionQuery action) {
        var user = Sessions.userOf(this.context.requireUser().userId());
        if (user == null) {
            throw new ApiException(Api.Error.SESSION_EXPIRED);
        }
        return user;
    }

}
