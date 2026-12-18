package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.store.api.session.SessionRenew;
import br.com.wdc.store.api.session.SessionStructs.SignedIn;

/** Whoever holds the refresh token of a session that has not ended gets a new access token. */
public final class SessionRenewImpl implements ApiImpl<SessionRenew, SignedIn>, ApiImpl.OwnTransactions {

    @Override
    public SignedIn run(SessionRenew action, ApiContext context) {
        AddressRateLimit.AUTH.check(context.clientAddress());
        var token = Sessions.required(action.refreshToken() == null ? null : action.refreshToken().token(), "token");
        return Sessions.signedIn(Sessions.service().refresh(token), null);
    }

}
