package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.HttpMethod;

/** An action whose answer may be absent. */
public final class Maybe implements ApiAction<Maybe.Outcome> {

    public static final Contract CONTRACT = new Contract();

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers.
     *
     * @param item the item, or {@code null} for none
     */
    public record Outcome(Item item) {
    }

    public static final class Contract extends ActionContract<Maybe, Item, Outcome> {

        private Contract() {
            super(HttpMethod.GET, "/maybe", "item", "Maybe an item", ActionAnswer.optional(Item.CODEC, Item.class));
        }

        @Override
        protected void write(ActionRequest request, Maybe action) {
            // nothing to send
        }

        @Override
        protected Maybe read(ActionRequest request) {
            return new Maybe();
        }

        @Override
        protected Outcome outcome(ApiReply<Item> reply) {
            return new Outcome(reply.body());
        }
    }
}
