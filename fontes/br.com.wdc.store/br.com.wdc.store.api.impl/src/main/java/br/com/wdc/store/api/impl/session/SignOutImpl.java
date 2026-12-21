package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.store.api.session.SignOut;

/** Whoever holds the refresh token of a session may end it. */
public final class SignOutImpl implements ApiImpl<SignOut, Void>, ApiImpl.OwnTransactions {

    @Override
    public Void run(SignOut action, ApiContext context) {
        // a body that names no token (null, or an object without them) signs nothing out
        Sessions.service().logout(given(action.refreshToken()), given(action.persistentToken()));
        return null;
    }

    private static String given(String token) {
        return token == null || token.isBlank() ? null : token;
    }

}
