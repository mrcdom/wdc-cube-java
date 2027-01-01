package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.HttpMethod;

/** An action that reports, whose contract declares no reports, at a route under the tasks. */
public final class Silent implements ApiAction.Reporting<Void, Integer> {

    public static final Contract CONTRACT = new Contract();

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    public static final class Contract extends ActionContract<Silent, Void, Void> {

        private Contract() {
            super(HttpMethod.POST, "/tasks/silent", "silent", "Says nothing", ActionAnswer.none());
        }

        @Override
        protected void write(ActionRequest request, Silent action) {
            // nothing to send
        }

        @Override
        protected Silent read(ActionRequest request) {
            return new Silent();
        }

        @Override
        protected Void outcome(ApiReply<Void> reply) {
            return null;
        }
    }
}
