package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiRegistry;

/** The implementation of each action of the session and sign-in subject; {@code StoreApiImpls} registers them all. */
public final class SessionApiImpls {

    private SessionApiImpls() {
        // prevent instantiation
    }

    /**
     * Registers each action of the subject with its implementation. A new action of the subject goes here. The
     * sign-ins of this registry count the calls per client address on their own ({@link AddressRateLimit}).
     */
    public static ApiRegistry register(ApiRegistry registry) {
        var addressLimit = AddressRateLimit.forSignIns();
        return registry
                .register(br.com.wdc.store.api.session.SignInChallenge.CONTRACT, new SignInChallengeImpl(addressLimit))
                .register(br.com.wdc.store.api.session.SignIn.CONTRACT, new SignInImpl(addressLimit))
                .register(br.com.wdc.store.api.session.SessionResume.CONTRACT, new SessionResumeImpl(addressLimit))
                .register(br.com.wdc.store.api.session.SessionRenew.CONTRACT, new SessionRenewImpl(addressLimit))
                .register(br.com.wdc.store.api.session.SignOut.CONTRACT, new SignOutImpl())
                .register(br.com.wdc.store.api.session.SessionQuery.CONTRACT, new SessionQueryImpl());
    }

}
