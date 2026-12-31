package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;

/** A public write. */
public final class PublicCreate implements ApiAction<PublicCreate.Outcome> {

    public static final Contract CONTRACT = new Contract();

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers.
     *
     * @param id what it made
     */
    public record Outcome(Long id) {
    }

    public static final class Contract extends ActionContract<PublicCreate, Long, Outcome> {

        private Contract() {
            super(HttpMethod.POST, "/public", "item", "Makes something for anyone", ActionAnswer.of(Codecs.LONG, Long.class));
            markPublic();
        }

        @Override
        protected void write(ActionRequest request, PublicCreate action) {
            // nothing to send
        }

        @Override
        protected PublicCreate read(ActionRequest request) {
            return new PublicCreate();
        }

        @Override
        protected Outcome outcome(ApiReply<Long> reply) {
            return new Outcome(reply.body());
        }
    }
}
