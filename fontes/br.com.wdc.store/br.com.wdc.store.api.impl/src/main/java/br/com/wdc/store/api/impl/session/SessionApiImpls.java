package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiRegistry;

/** The implementation of each action of the session and sign-in subject; {@code StoreApiImpls} registers them all. */
public final class SessionApiImpls {

    private SessionApiImpls() {
        // prevent instantiation
    }

    /** Registers each action of the subject with its implementation. A new action of the subject goes here. */
    public static ApiRegistry register(ApiRegistry registry) {
        return registry
                .register(br.com.wdc.store.api.session.SignInChallenge.CONTRACT, new SignInChallengeImpl())
                .register(br.com.wdc.store.api.session.SignIn.CONTRACT, new SignInImpl())
                .register(br.com.wdc.store.api.session.SessionResume.CONTRACT, new SessionResumeImpl())
                .register(br.com.wdc.store.api.session.SessionRenew.CONTRACT, new SessionRenewImpl())
                .register(br.com.wdc.store.api.session.SignOut.CONTRACT, new SignOutImpl())
                .register(br.com.wdc.store.api.session.SessionQuery.CONTRACT, new SessionQueryImpl());
    }

}
