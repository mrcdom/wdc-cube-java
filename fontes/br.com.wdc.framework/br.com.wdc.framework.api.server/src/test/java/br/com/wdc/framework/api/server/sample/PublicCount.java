package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;

/** Counts, reporting each step, with no session: a public action that reports how far it got. */
public final class PublicCount implements ApiAction.Reporting<PublicCount.Outcome, ItemImport.Done> {

    public static final Contract CONTRACT = new Contract();

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /**
     * What it answers.
     *
     * @param counted how far it counted
     */
    public record Outcome(Long counted) {
    }

    public static final class Contract extends ActionContract<PublicCount, Long, Outcome> {

        private Contract() {
            super(HttpMethod.POST, "/count", "count", "Counts", ActionAnswer.of(Codecs.LONG, Long.class));
            reports(ItemImport.Done.CODEC, ItemImport.Done.class, "How far it got");
            markPublic();
        }

        @Override
        protected void write(ActionRequest request, PublicCount action) {
            // nothing to send
        }

        @Override
        protected PublicCount read(ActionRequest request) {
            return new PublicCount();
        }

        @Override
        protected Outcome outcome(ApiReply<Long> reply) {
            return new Outcome(reply.body());
        }
    }
}
