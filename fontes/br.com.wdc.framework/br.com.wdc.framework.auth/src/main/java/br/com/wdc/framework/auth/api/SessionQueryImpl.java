package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.api.session.SessionQuery;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;

/** The user of the session; a session whose user is gone is over. */
public final class SessionQueryImpl implements ApiImpl<SessionQuery, SessionUser> {

    @Override
    public SessionUser run(SessionQuery action, ApiContext context) {
        var user = Sessions.userOf(context.requireUser().userId());
        if (user == null) {
            throw new ApiException(Api.Error.SESSION_EXPIRED);
        }
        return user;
    }

}
