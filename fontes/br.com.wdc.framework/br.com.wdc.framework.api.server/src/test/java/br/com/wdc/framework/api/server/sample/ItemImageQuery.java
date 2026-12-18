package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;

public class ItemImageQuery {

    public static final AtomicReference<ApiRun<ItemImageQuery, byte[]>> RUN = new AtomicReference<>(
            ItemImageQuery::remote);

    private Long itemId;

    public ItemImageQuery withItemId(Long itemId) {
        this.itemId = itemId;
        return this;
    }

    public Long itemId() {
        return itemId;
    }

    @Public
    public byte[] run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static byte[] remote(ItemImageQuery action, ApiSession session) {
        return HttpCall.current().get("/items/{itemId}/image")
                .path("itemId", action.itemId)
                .call(session, Codecs.BYTES);
    }

}
