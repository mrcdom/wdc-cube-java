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

public final class ItemDelete implements ApiAction<ItemDelete.Outcome> {

    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers: no body.
     *
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ApiTiming timing) {
    }

    private final Long itemId;

    public ItemDelete() {
        this(null);
    }

    private ItemDelete(Long itemId) {
        this.itemId = itemId;
    }

    public ItemDelete withItemId(Long itemId) {
        return new ItemDelete(itemId);
    }

    public Long itemId() {
        return itemId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<ItemDelete, Void, Outcome> {

        private final ActionParam<Long> itemId = path("itemId", ParamType.LONG, "The item");

        private Contract() {
            super(HttpMethod.DELETE, "/items/{itemId}", "item", "Deletes an item", ActionAnswer.none());
        }

        @Override
        protected void write(ActionRequest request, ItemDelete action) {
            request.set(itemId, action.itemId());
        }

        @Override
        protected ItemDelete read(ActionRequest request) {
            return new ItemDelete()
                    .withItemId(request.get(itemId));
        }

        @Override
        protected Outcome outcome(ApiReply<Void> reply) {
            return new Outcome(reply.timing());
        }
    }

}
