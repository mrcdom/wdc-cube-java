package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.session.SignInChallenge.Challenge;
import br.com.wdc.framework.api.session.SignInChallenge;

/**
 * Anyone may start a sign-in; an unknown user gets made-up parameters, so the answer does not tell who exists. Too
 * many sign-ins at once are told {@code api.TOO_MANY_REQUESTS}.
 */
public final class SignInChallengeImpl implements ApiCall<SignInChallenge, Challenge>, ApiCall.OwnTransactions {

    private final AddressRateLimit addressLimit;
    private final ApiContext context;

    SignInChallengeImpl(AddressRateLimit addressLimit, ApiContext context) {
        this.addressLimit = addressLimit;
        this.context = context;
    }

    @Override
    public Challenge run(SignInChallenge action) {
        this.addressLimit.check(this.context.clientAddress());
        // what the wire's codec refuses, refused for a caller in the process too
        var userName = Codecs.required(action.user()
                .userName(), "userName", "who signs in");
        var challenge = Sessions.service()
                .challenge(userName);
        return new Challenge(challenge.nonce(), challenge.salt(), challenge.iterations(),
                String.valueOf(challenge.expiresAt()));
    }

}
