package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;

public class ItemImageQuery {

    public static final AtomicReference<ApiRun<ItemImageQuery, Outcome>> RUN = new AtomicReference<>(
            ItemImageQuery::remote);

    /**
     * What it answers.
     *
     * @param image  the image's bytes
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(byte[] image, ApiTiming timing) {
    }

    private Long itemId;

    public ItemImageQuery withItemId(Long itemId) {
        this.itemId = itemId;
        return this;
    }

    public Long itemId() {
        return itemId;
    }

    @Public
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ItemImageQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/items/{itemId}/image")
                .path("itemId", action.itemId)
                .call(session, Codecs.BYTES);
        return new Outcome(reply.body(), reply.timing());
    }

}
