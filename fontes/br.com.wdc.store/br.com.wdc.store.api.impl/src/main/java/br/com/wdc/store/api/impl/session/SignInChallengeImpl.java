package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.store.api.session.SignInChallenge.Challenge;
import br.com.wdc.store.api.session.SignInChallenge;

/**
 * Anyone may start a sign-in; an unknown user gets made-up parameters, so the answer does not tell who exists. Too
 * many sign-ins at once are told {@code api.TOO_MANY_REQUESTS}.
 */
public final class SignInChallengeImpl implements ApiImpl<SignInChallenge, Challenge>, ApiImpl.OwnTransactions {

    private final AddressRateLimit addressLimit;

    SignInChallengeImpl(AddressRateLimit addressLimit) {
        this.addressLimit = addressLimit;
    }

    @Override
    public Challenge run(SignInChallenge action, ApiContext context) {
        this.addressLimit.check(context.clientAddress());
        var userName = action.user()
                .userName();
        var challenge = Sessions.service()
                .challenge(userName);
        return new Challenge(challenge.nonce(), challenge.salt(), challenge.iterations(),
                String.valueOf(challenge.expiresAt()));
    }

}
