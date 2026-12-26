package br.com.wdc.framework.auth.api;

import java.time.Clock;
import java.util.function.IntSupplier;

import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.framework.api.session.SessionQuery;
import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionResume;
import br.com.wdc.framework.api.session.SignIn;
import br.com.wdc.framework.api.session.SignInChallenge;
import br.com.wdc.framework.api.session.SignOut;

/**
 * The implementation of each action of the session and sign-in subject ({@code SessionApi.ALL}), over the
 * {@code AuthenticationServiceImpl} the host installs in {@code AuthenticationService.BEAN}, and its users.
 */
public final class SessionApiImpls {

    private SessionApiImpls() {
        // prevent instantiation
    }

    /**
     * Registers each action of the subject with its implementation. The sign-ins of this registry count the calls per
     * client address on their own ({@link AddressRateLimit}).
     *
     * @param signInsPerMinute the sign-in calls one client address may make per minute, read on each call; {@code <= 0}:
     *                         no limit
     */
    public static ApiRegistry register(ApiRegistry registry, IntSupplier signInsPerMinute) {
        var addressLimit = new AddressRateLimit(signInsPerMinute, Clock.systemUTC());
        return registry
                .register(SignInChallenge.CONTRACT, new SignInChallengeImpl(addressLimit))
                .register(SignIn.CONTRACT, new SignInImpl(addressLimit))
                .register(SessionResume.CONTRACT, new SessionResumeImpl(addressLimit))
                .register(SessionRenew.CONTRACT, new SessionRenewImpl(addressLimit))
                .register(SignOut.CONTRACT, new SignOutImpl())
                .register(SessionQuery.CONTRACT, new SessionQueryImpl());
    }

}
