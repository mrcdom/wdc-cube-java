package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;

/** Whoever holds the refresh token of a session that has not ended gets a new access token. */
public final class SessionRenewImpl implements ApiCall<SessionRenew, SignedIn>, ApiCall.OwnTransactions {

    private final AddressRateLimit addressLimit;
    private final ApiContext context;

    SessionRenewImpl(AddressRateLimit addressLimit, ApiContext context) {
        this.addressLimit = addressLimit;
        this.context = context;
    }

    @Override
    public SignedIn run(SessionRenew action) {
        this.addressLimit.check(this.context.clientAddress());
        // what the wire's codec refuses, refused for a caller in the process too
        var given = Codecs.required(action.refreshToken(), "refreshToken", "the renewal");
        return Sessions.signedIn(Sessions.service()
                .renew(Codecs.required(given.token(), "token", "the token")));
    }

}
