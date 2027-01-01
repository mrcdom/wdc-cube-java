package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/** Finds an item; item 7 fails with an error the action does not declare. */
public final class ItemQueryImpl implements ApiCall<ItemQuery, Item> {

    private final ItemShelf shelf;
    private final ApiContext context;
    public ItemQueryImpl(ItemShelf shelf, ApiContext context) {
        this.shelf = shelf;
        this.context = context;
    }

    @Override
    public Item run(ItemQuery action) {
        this.shelf.lastContext = this.context;
        if (action.itemId() == 7L) {
            throw new ApiException(ItemError.DUPLICATE); // a failure ItemQuery does not declare
        }
        var item = this.shelf.items.get(action.itemId());
        if (item == null) {
            throw new ApiException(ItemError.NOT_FOUND);
        }
        this.context.header(ItemQuery.SOURCE_HEADER, "memory");
        return item;
    }
}
