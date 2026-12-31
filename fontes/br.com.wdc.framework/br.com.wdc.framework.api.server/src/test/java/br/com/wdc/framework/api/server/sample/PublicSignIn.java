package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;

/** A public write that gives credentials: it keeps no answer. */
public final class PublicSignIn implements ApiAction<PublicCreate.Outcome> {

    public static final Contract CONTRACT = new Contract();

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<PublicSignIn, Long, PublicCreate.Outcome> {

        private Contract() {
            super(HttpMethod.POST, "/sign-in", "item", "Gives credentials", ActionAnswer.of(Codecs.LONG, Long.class));
            markPublic();
            keepNoAnswer();
        }

        @Override
        protected void write(ActionRequest request, PublicSignIn action) {
            // nothing to send
        }

        @Override
        protected PublicSignIn read(ActionRequest request) {
            return new PublicSignIn();
        }

        @Override
        protected PublicCreate.Outcome outcome(ApiReply<Long> reply) {
            return new PublicCreate.Outcome(reply.body());
        }
    }
}
