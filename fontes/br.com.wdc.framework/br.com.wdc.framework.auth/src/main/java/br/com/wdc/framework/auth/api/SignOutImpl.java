package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.session.SignOut;

/** Whoever holds the refresh token of a session may end it. */
public final class SignOutImpl implements ApiCall<SignOut, Void>, ApiCall.OwnTransactions {

    @Override
    public Void run(SignOut action) {
        // a body that names no token (null, or an object without them) signs nothing out
        Sessions.service().logout(given(action.refreshToken()), given(action.persistentToken()));
        return null;
    }

    private static String given(String token) {
        return token == null || token.isBlank() ? null : token;
    }

}
