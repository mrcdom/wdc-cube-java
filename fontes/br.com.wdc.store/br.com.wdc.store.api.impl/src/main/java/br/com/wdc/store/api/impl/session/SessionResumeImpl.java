package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.store.api.session.SessionResume;
import br.com.wdc.store.api.session.SessionStructs.SignedIn;

/** Whoever holds a valid persistent token gets a session of its user. */
public final class SessionResumeImpl implements ApiImpl<SessionResume, SignedIn>, ApiImpl.OwnTransactions {

    private final AddressRateLimit addressLimit;

    SessionResumeImpl(AddressRateLimit addressLimit) {
        this.addressLimit = addressLimit;
    }

    @Override
    public SignedIn run(SessionResume action, ApiContext context) {
        this.addressLimit.check(context.clientAddress());
        return Sessions.signedIn(Sessions.service()
                .loginWithPersistentToken(action.persistentToken()
                        .token()));
    }

}
