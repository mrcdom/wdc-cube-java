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

public final class ItemImageQuery implements ApiAction<ItemImageQuery.Outcome> {

    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param image  the image's bytes
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(byte[] image, ApiTiming timing) {
    }

    private final Long itemId;

    public ItemImageQuery() {
        this(null);
    }

    private ItemImageQuery(Long itemId) {
        this.itemId = itemId;
    }

    public ItemImageQuery withItemId(Long itemId) {
        return new ItemImageQuery(itemId);
    }

    public Long itemId() {
        return itemId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<ItemImageQuery, byte[], Outcome> {

        private final ActionParam<Long> itemId = path("itemId", ParamType.LONG, "The item");

        private Contract() {
            super(HttpMethod.GET, "/items/{itemId}/image", "item", "Reads the picture of an item",
                    ActionAnswer.bytes());
            markPublic();
        }

        @Override
        protected void write(ActionRequest request, ItemImageQuery action) {
            request.set(itemId, action.itemId());
        }

        @Override
        protected ItemImageQuery read(ActionRequest request) {
            return new ItemImageQuery()
                    .withItemId(request.get(itemId));
        }

        @Override
        protected Outcome outcome(ApiReply<byte[]> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
