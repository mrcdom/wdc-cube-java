package br.com.wdc.framework.api.server.sample;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;

public class ItemCreate {

    public static final AtomicReference<ApiRun<ItemCreate, Outcome>> RUN = new AtomicReference<>(ItemCreate::remote);

    /**
     * What it answers.
     *
     * @param itemId the id of the item made
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Long itemId, ApiTiming timing) {
    }

    private Item item;

    public ItemCreate withItem(Item item) {
        this.item = item;
        return this;
    }

    public Item item() {
        return item;
    }

    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ItemCreate action, ApiSession session) {
        var reply = HttpCall.current().post("/items")
                .body(action.item, Item.CODEC)
                .errors(ItemError.DUPLICATE)
                .call(session, Codecs.LONG);
        return new Outcome(reply.body(), reply.timing());
    }

}
