package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;

public class ItemDelete {

    public static final AtomicReference<ApiRun<ItemDelete, Void>> RUN = new AtomicReference<>(ItemDelete::remote);

    private Long itemId;

    public ItemDelete withItemId(Long itemId) {
        this.itemId = itemId;
        return this;
    }

    public Long itemId() {
        return itemId;
    }

    public Void run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Void remote(ItemDelete action, ApiSession session) {
        return HttpCall.current().delete("/items/{itemId}")
                .path("itemId", action.itemId)
                .call(session, Codecs.VOID);
    }

}
