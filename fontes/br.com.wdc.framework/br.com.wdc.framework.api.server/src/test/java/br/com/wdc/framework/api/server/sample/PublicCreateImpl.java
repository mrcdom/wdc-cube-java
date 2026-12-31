package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/** Counts the calls that made something, after what the test runs first; it answers the count. */
public final class PublicCreateImpl implements ApiCall<PublicCreate, Long> {

    private final ItemShelf shelf;
    private final Runnable first;

    public PublicCreateImpl(ItemShelf shelf, ApiContext context) {
        this(shelf, () -> {
            // nothing before it counts
        });
    }

    /** @param first what runs before it counts: a test that holds the call there */
    public PublicCreateImpl(ItemShelf shelf, Runnable first) {
        this.shelf = shelf;
        this.first = first;
    }

    @Override
    public Long run(PublicCreate action) {
        this.first.run();
        return (long) this.shelf.creates.incrementAndGet();
    }
}
