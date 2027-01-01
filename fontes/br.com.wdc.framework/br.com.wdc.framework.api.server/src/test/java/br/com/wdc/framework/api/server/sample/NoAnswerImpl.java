package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;

/**
 * Answers nothing, whatever the action: for a test of the registry, where what runs does not matter.
 *
 * @param <A> the action
 * @param <B> the body it would answer
 */
public final class NoAnswerImpl<A, B> implements ApiCall<A, B> {

    public NoAnswerImpl(ApiContext context) {
        // nothing of the call to keep
    }

    @Override
    public B run(A action) {
        return null;
    }
}
