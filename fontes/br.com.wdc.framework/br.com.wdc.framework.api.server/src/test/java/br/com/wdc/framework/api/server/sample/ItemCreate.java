package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;

public class ItemCreate {

    public static final AtomicReference<ApiRun<ItemCreate, Long>> RUN = new AtomicReference<>(ItemCreate::remote);

    private Item item;

    public ItemCreate withItem(Item item) {
        this.item = item;
        return this;
    }

    public Item item() {
        return item;
    }

    public Long run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Long remote(ItemCreate action, ApiSession session) {
        return HttpCall.current().post("/items")
                .body(action.item, Item.CODEC)
                .errors(ItemError.DUPLICATE)
                .call(session, Codecs.LONG);
    }

}
