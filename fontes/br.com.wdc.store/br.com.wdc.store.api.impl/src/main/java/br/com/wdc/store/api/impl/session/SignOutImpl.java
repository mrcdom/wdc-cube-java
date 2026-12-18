package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.store.api.session.SignOut;

/** Whoever holds the refresh token of a session may end it. */
public final class SignOutImpl implements ApiImpl<SignOut, Void>, ApiImpl.OwnTransactions {

    @Override
    public Void run(SignOut action, ApiContext context) {
        var token = action.refreshToken() == null ? null : action.refreshToken().token();
        if (token != null && !token.isBlank()) {
            Sessions.service().logout(token);
        }
        return null;
    }

}
