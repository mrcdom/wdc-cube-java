package br.com.wdc.framework.api.server.sample;

import static org.junit.Assert.assertNull;

import java.nio.charset.StandardCharsets;

import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/** Answers an item's image, as bytes; it checks that a call with no session has no user. */
public final class ItemImageQueryImpl implements ApiCall<ItemImageQuery, byte[]> {

    private final ItemShelf shelf;
    private final ApiContext context;

    public ItemImageQueryImpl(ItemShelf shelf, ApiContext context) {
        this.shelf = shelf;
        this.context = context;
    }

    @Override
    public byte[] run(ItemImageQuery action) {
        this.shelf.lastContext = this.context;
        assertNull("a public action called without a session has no user", this.context.user());
        return ("image-" + action.itemId()).getBytes(StandardCharsets.UTF_8);
    }
}
