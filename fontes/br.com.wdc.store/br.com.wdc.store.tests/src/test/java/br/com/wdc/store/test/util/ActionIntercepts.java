package br.com.wdc.store.test.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.cube.session.SessionApplication;

/**
 * What a test puts around some actions of the clients it makes: an action of a class it intercepts runs through the
 * test's stand-in, which may run it on ({@code next}), hold it, or fail it; every other action runs as the environment
 * runs it.
 */
public final class ActionIntercepts {

    /** What runs in place of an action: {@code next} runs it as it would have run. */
    @FunctionalInterface
    public interface Around<A extends ApiAction<O>, O> {
        O run(A action, ActionRunner next);
    }

    private final Map<Class<?>, Around<?, ?>> arounds = new ConcurrentHashMap<>();

    /** From now on, each action of {@code type} runs through {@code around}. */
    public <A extends ApiAction<O>, O> ActionIntercepts around(Class<A> type, Around<A, O> around) {
        this.arounds.put(type, around);
        return this;
    }

    /** The actions of {@code type} run as the environment runs them again. */
    public void clear(Class<?> type) {
        this.arounds.remove(type);
    }

    /** A runner that runs through {@code next}, with these intercepts around it. */
    public ActionRunner over(ActionRunner next) {
        return new ActionRunner() {
            @Override
            public <O> O run(ApiAction<O> action) {
                @SuppressWarnings("unchecked")
                var around = (Around<ApiAction<O>, O>) ActionIntercepts.this.arounds.get(action.getClass());
                return around == null ? next.run(action) : around.run(action, next);
            }

            @Override
            public <O, P> O run(ApiAction.Reporting<O, P> action, ProgressSink<? super P> progress) {
                @SuppressWarnings("unchecked")
                var around = (Around<ApiAction<O>, O>) ActionIntercepts.this.arounds.get(action.getClass());
                return around == null ? next.run(action, progress) : around.run(action, next);
            }
        };
    }

    /** The runners of the test environment ({@link TestEnvironment#actions}), with these intercepts around them. */
    public SessionApplication.ActionsOf overTheEnvironment() {
        return (session, clientAddress, locale, clock) -> over(TestEnvironment.actions(session, clientAddress, locale,
                clock));
    }
}
