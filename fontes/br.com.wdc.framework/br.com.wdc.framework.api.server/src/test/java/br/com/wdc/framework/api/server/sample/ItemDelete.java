package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;

public class ItemDelete {

    public static final AtomicReference<ApiRun<ItemDelete, Outcome>> RUN = new AtomicReference<>(ItemDelete::remote);

    /**
     * What it answers: no body.
     *
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ApiTiming timing) {
    }

    private Long itemId;

    public ItemDelete withItemId(Long itemId) {
        this.itemId = itemId;
        return this;
    }

    public Long itemId() {
        return itemId;
    }

    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ItemDelete action, ApiSession session) {
        var reply = HttpCall.current().delete("/items/{itemId}")
                .path("itemId", action.itemId)
                .call(session, Codecs.VOID);
        return new Outcome(reply.timing());
    }

}
