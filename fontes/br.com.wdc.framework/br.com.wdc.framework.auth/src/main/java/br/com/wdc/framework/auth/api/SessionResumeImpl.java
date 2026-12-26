package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.api.session.SessionResume;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;

/** Whoever holds a valid persistent token gets a session of its user. */
public final class SessionResumeImpl implements ApiImpl<SessionResume, SignedIn>, ApiImpl.OwnTransactions {

    private final AddressRateLimit addressLimit;

    SessionResumeImpl(AddressRateLimit addressLimit) {
        this.addressLimit = addressLimit;
    }

    @Override
    public SignedIn run(SessionResume action, ApiContext context) {
        this.addressLimit.check(context.clientAddress());
        // what the wire's codec refuses, refused for a caller in the process too
        var given = Codecs.required(action.persistentToken(), "persistentToken", "the resume");
        return Sessions.signedIn(Sessions.service()
                .loginWithPersistentToken(Codecs.required(given.token(), "token", "the token")));
    }

}
