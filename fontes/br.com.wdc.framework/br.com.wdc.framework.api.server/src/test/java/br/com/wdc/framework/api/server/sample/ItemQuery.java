package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpCall;

public class ItemQuery {

    public static final AtomicReference<ApiRun<ItemQuery, Outcome>> RUN = new AtomicReference<>(ItemQuery::remote);

    /** The header the implementation says where it found the item in. */
    public static final String SOURCE_HEADER = "X-Item-Source";

    /**
     * What it answers.
     *
     * @param item   the item
     * @param source where the server found it, from the {@value #SOURCE_HEADER} header
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Item item, String source, ApiTiming timing) {
    }

    private Long itemId;

    public ItemQuery withItemId(Long itemId) {
        this.itemId = itemId;
        return this;
    }

    public Long itemId() {
        return itemId;
    }

    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ItemQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/items/{itemId}")
                .path("itemId", action.itemId)
                .errors(ItemError.NOT_FOUND)
                .call(session, Item.CODEC);
        return new Outcome(reply.body(), reply.header(SOURCE_HEADER), reply.timing());
    }

}
