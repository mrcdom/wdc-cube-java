package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.domain.exception.TooManyRequestsException;
import br.com.wdc.store.api.session.SignInChallenge.Challenge;
import br.com.wdc.store.api.session.SignInChallenge;

/** Anyone may start a sign-in; an unknown user gets made-up parameters, so the answer does not tell who exists. */
public final class SignInChallengeImpl implements ApiImpl<SignInChallenge, Challenge>, ApiImpl.OwnTransactions {

    @Override
    public Challenge run(SignInChallenge action, ApiContext context) {
        AddressRateLimit.AUTH.check(context.clientAddress());
        var userName = Sessions.required(action.user() == null ? null : action.user().userName(), "userName");
        try {
            var challenge = Sessions.service().challenge(userName);
            return new Challenge(challenge.nonce(), challenge.salt(), challenge.iterations(),
                    String.valueOf(challenge.expiresAt()));
        } catch (TooManyRequestsException refused) {
            throw Sessions.tooMany(refused);
        }
    }

}
