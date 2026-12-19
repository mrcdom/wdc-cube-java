package br.com.wdc.store.api.impl.session;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.domain.exception.TooManyRequestsException;
import br.com.wdc.store.api.session.SignIn;
import br.com.wdc.store.api.session.SessionStructs.SignedIn;

/**
 * Anyone may answer a challenge. A wrong proof, an unknown or spent nonce and an unknown user get the same answer;
 * the failure is counted and the nonce spent, whatever the answer — the service keeps its own transactions.
 */
public final class SignInImpl implements ApiImpl<SignIn, SignedIn>, ApiImpl.OwnTransactions {

    @Override
    public SignedIn run(SignIn action, ApiContext context) {
        AddressRateLimit.AUTH.check(context.clientAddress());
        var credentials = action.credentials();
        var userName = Sessions.required(credentials == null ? null : credentials.userName(), "userName");
        var proof = Sessions.required(credentials.proof(), "proof");
        var nonce = Sessions.required(credentials.nonce(), "nonce");
        var service = Sessions.service();
        try {
            var result = service.login(userName, proof, nonce);
            var persistentToken = result == null ? null : service.createPersistentToken(result.userId(), userName);
            return Sessions.signedIn(result, persistentToken);
        } catch (TooManyRequestsException refused) {
            throw Sessions.tooMany(refused);
        }
    }

}
