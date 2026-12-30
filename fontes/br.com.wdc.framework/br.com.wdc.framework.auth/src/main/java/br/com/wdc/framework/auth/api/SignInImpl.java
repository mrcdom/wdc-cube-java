package br.com.wdc.framework.auth.api;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.session.SignIn;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;

/**
 * Anyone may answer a challenge. A wrong proof, an unknown or spent nonce and an unknown user get the same answer;
 * the failure is counted and the nonce spent, whatever the answer — the service keeps its own transactions. A user who
 * failed too often is told {@code api.TOO_MANY_REQUESTS}, with the seconds to wait.
 */
public final class SignInImpl implements ApiCall<SignIn, SignedIn>, ApiCall.OwnTransactions {

    private final AddressRateLimit addressLimit;
    private final ApiContext context;

    SignInImpl(AddressRateLimit addressLimit, ApiContext context) {
        this.addressLimit = addressLimit;
        this.context = context;
    }

    @Override
    public SignedIn run(SignIn action) {
        this.addressLimit.check(this.context.clientAddress());
        var credentials = action.credentials();
        // what the wire's codec refuses, refused for a caller in the process too
        Codecs.required(credentials.userName(), "userName", "the credentials");
        Codecs.required(credentials.proof(), "proof", "the credentials");
        Codecs.required(credentials.nonce(), "nonce", "the credentials");
        // the client keeps the user signed in: the persistent token is made for what the proof was checked against
        return Sessions.signedIn(Sessions.service()
                .signIn(credentials.userName(), credentials.proof(), credentials.nonce(), true));
    }

}
