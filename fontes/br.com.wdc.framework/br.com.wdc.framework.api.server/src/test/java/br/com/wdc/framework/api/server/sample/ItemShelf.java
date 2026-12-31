package br.com.wdc.framework.api.server.sample;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import br.com.wdc.framework.api.server.ApiContext;

/**
 * What the sample implementations share: the items they keep in memory, and what a test reads of their calls. A test
 * makes one and hands it to each factory.
 */
public final class ItemShelf {

    /** The items, by id. */
    public final Map<Long, Item> items = new ConcurrentHashMap<>();

    /** The calls that made something: an item, or a public write. */
    public final AtomicInteger creates = new AtomicInteger();

    private final AtomicLong ids = new AtomicLong();
    private final BooleanSupplier inTransaction;

    /** The context the last call of {@link ItemQuery} or {@link ItemImageQuery} ran with. */
    public volatile ApiContext lastContext;

    /** @param inTransaction whether a transaction is open now */
    public ItemShelf(BooleanSupplier inTransaction) {
        this.inTransaction = inTransaction;
    }

    /** Whether a transaction is open now. */
    public boolean inTransaction() {
        return inTransaction.getAsBoolean();
    }

    /** The id of the next item. */
    long nextId() {
        return ids.incrementAndGet();
    }
}
