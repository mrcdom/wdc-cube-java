package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;

public final class ItemCreate implements ApiAction<ItemCreate.Outcome> {

    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param itemId the id of the item made
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Long itemId, ApiTiming timing) {
    }

    private final Item item;

    public ItemCreate() {
        this(null);
    }

    private ItemCreate(Item item) {
        this.item = item;
    }

    public ItemCreate withItem(Item item) {
        return new ItemCreate(item);
    }

    public Item item() {
        return item;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<ItemCreate, Long, Outcome> {

        private final ActionBody<Item> item = body(Item.CODEC, Item.class, "The item");

        private Contract() {
            super(HttpMethod.POST, "/items", "item", "Makes an item", ActionAnswer.of(Codecs.LONG, Long.class),
                    ItemError.DUPLICATE);
        }

        @Override
        protected void write(ActionRequest request, ItemCreate action) {
            request.setBody(item, action.item());
        }

        @Override
        protected ItemCreate read(ActionRequest request) {
            return new ItemCreate()
                    .withItem(request.body(item));
        }

        @Override
        protected Outcome outcome(ApiReply<Long> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
