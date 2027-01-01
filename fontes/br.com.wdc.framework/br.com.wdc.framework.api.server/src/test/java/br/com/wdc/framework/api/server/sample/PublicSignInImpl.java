package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/** Counts the calls, as a sign-in that gives new credentials each time would. */
public final class PublicSignInImpl implements ApiCall<PublicSignIn, Long> {

    private final ItemShelf shelf;
    public PublicSignInImpl(ItemShelf shelf, ApiContext context) {
        this.shelf = shelf;
    }

    @Override
    public Long run(PublicSignIn action) {
        return (long) this.shelf.creates.incrementAndGet();
    }
}
