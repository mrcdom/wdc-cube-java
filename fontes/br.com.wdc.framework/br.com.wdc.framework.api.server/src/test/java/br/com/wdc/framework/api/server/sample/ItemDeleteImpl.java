package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/** Removes an item; item 13 fails with what no action declares. */
public final class ItemDeleteImpl implements ApiCall<ItemDelete, Void> {

    private final ItemShelf shelf;
    public ItemDeleteImpl(ItemShelf shelf, ApiContext context) {
        this.shelf = shelf;
    }

    @Override
    public Void run(ItemDelete action) {
        if (action.itemId() == 13L) {
            throw new IllegalStateException("boom");
        }
        this.shelf.items.remove(action.itemId());
        return null;
    }
}
