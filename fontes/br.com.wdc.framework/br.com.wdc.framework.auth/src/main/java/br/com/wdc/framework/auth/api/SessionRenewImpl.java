package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;

/** Whoever holds the refresh token of a session that has not ended gets a new access token. */
public final class SessionRenewImpl implements ApiImpl<SessionRenew, SignedIn>, ApiImpl.OwnTransactions {

    private final AddressRateLimit addressLimit;

    SessionRenewImpl(AddressRateLimit addressLimit) {
        this.addressLimit = addressLimit;
    }

    @Override
    public SignedIn run(SessionRenew action, ApiContext context) {
        this.addressLimit.check(context.clientAddress());
        // what the wire's codec refuses, refused for a caller in the process too
        var given = Codecs.required(action.refreshToken(), "refreshToken", "the renewal");
        return Sessions.signedIn(Sessions.service()
                .refresh(Codecs.required(given.token(), "token", "the token")));
    }

}
