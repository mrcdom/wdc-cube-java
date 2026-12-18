package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.HttpCall;

public class ItemQuery {

    public static final AtomicReference<ApiRun<ItemQuery, Item>> RUN = new AtomicReference<>(ItemQuery::remote);

    private Long itemId;

    public ItemQuery withItemId(Long itemId) {
        this.itemId = itemId;
        return this;
    }

    public Long itemId() {
        return itemId;
    }

    public Item run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Item remote(ItemQuery action, ApiSession session) {
        return HttpCall.current().get("/items/{itemId}")
                .path("itemId", action.itemId)
                .errors(ItemError.NOT_FOUND)
                .call(session, Item.CODEC);
    }

}
