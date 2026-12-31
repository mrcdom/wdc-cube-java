package br.com.wdc.framework.api.server.sample;

import static org.junit.Assert.assertTrue;

import java.util.Map;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/** Makes an item, refusing a name another has; it checks that it runs inside a transaction. */
public final class ItemCreateImpl implements ApiCall<ItemCreate, Long> {

    private final ItemShelf shelf;

    public ItemCreateImpl(ItemShelf shelf, ApiContext context) {
        this.shelf = shelf;
    }

    @Override
    public Long run(ItemCreate action) {
        assertTrue("a write runs in a transaction", this.shelf.inTransaction());
        this.shelf.creates.incrementAndGet();
        var name = action.item()
                .name();
        if (this.shelf.items.values()
                .stream()
                .anyMatch(i -> i.name()
                        .equals(name))) {
            throw new ApiException(ItemError.DUPLICATE, Map.of("name", name));
        }
        var id = this.shelf.nextId();
        this.shelf.items.put(id, new Item(id, name, action.item()
                .tags()));
        return id;
    }
}
