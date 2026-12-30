package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.session.SessionResume;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;

/** Whoever holds a valid persistent token gets a session of its user. */
public final class SessionResumeImpl implements ApiCall<SessionResume, SignedIn>, ApiCall.OwnTransactions {

    private final AddressRateLimit addressLimit;
    private final ApiContext context;

    SessionResumeImpl(AddressRateLimit addressLimit, ApiContext context) {
        this.addressLimit = addressLimit;
        this.context = context;
    }

    @Override
    public SignedIn run(SessionResume action) {
        this.addressLimit.check(this.context.clientAddress());
        // what the wire's codec refuses, refused for a caller in the process too
        var given = Codecs.required(action.persistentToken(), "persistentToken", "the resume");
        return Sessions.signedIn(Sessions.service()
                .resume(Codecs.required(given.token(), "token", "the token")));
    }

}
