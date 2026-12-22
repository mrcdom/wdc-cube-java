package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.ParamType;

public final class ItemQuery implements ApiAction<ItemQuery.Outcome> {

    public static final Contract CONTRACT = new Contract();

    /** The header the implementation tells where it found the item in. */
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

    private final Long itemId;

    public ItemQuery() {
        this(null);
    }

    private ItemQuery(Long itemId) {
        this.itemId = itemId;
    }

    public ItemQuery withItemId(Long itemId) {
        return new ItemQuery(itemId);
    }

    public Long itemId() {
        return itemId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<ItemQuery, Item, Outcome> {

        private final ActionParam<Long> itemId = path("itemId", ParamType.LONG, "The item");

        private Contract() {
            super(HttpMethod.GET, "/items/{itemId}", "item", "Reads an item", ActionAnswer.of(Item.CODEC, Item.class),
                    ItemError.NOT_FOUND);
        }

        @Override
        protected void write(ActionRequest request, ItemQuery action) {
            request.set(itemId, action.itemId());
        }

        @Override
        protected ItemQuery read(ActionRequest request) {
            return new ItemQuery()
                    .withItemId(request.get(itemId));
        }

        @Override
        protected Outcome outcome(ApiReply<Item> reply) {
            return new Outcome(reply.body(), reply.header(SOURCE_HEADER), reply.timing());
        }
    }

}
