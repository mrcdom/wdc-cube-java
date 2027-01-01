package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;

/** Another action on the route of {@link PublicCreate}. */
public final class OtherPublicCreate implements ApiAction<PublicCreate.Outcome> {

    public static final Contract CONTRACT = new Contract();

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<OtherPublicCreate, Long, PublicCreate.Outcome> {

        private Contract() {
            super(HttpMethod.POST, "/public", "item", "The same route", ActionAnswer.of(Codecs.LONG, Long.class));
        }

        @Override
        protected void write(ActionRequest request, OtherPublicCreate action) {
            // nothing to send
        }

        @Override
        protected OtherPublicCreate read(ActionRequest request) {
            return new OtherPublicCreate();
        }

        @Override
        protected PublicCreate.Outcome outcome(ApiReply<Long> reply) {
            return new PublicCreate.Outcome(reply.body());
        }
    }
}
