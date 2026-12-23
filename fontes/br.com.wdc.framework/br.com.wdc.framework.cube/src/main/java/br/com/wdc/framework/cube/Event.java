package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingRunnable;

/**
 * An action with no values that a remote client fires: {@code public final Event onBuy = event(1);} in the scope,
 * {@code scope.onBuy.bind(this::onBuy)} in the presenter. See {@link ScopeEvent}.
 */
public final class Event extends ScopeEvent implements Action {

    Event(Scope owner, int code) {
        super(owner, code, List.of());
    }

    /** What the event does, once. */
    public void bind(ThrowingRunnable body) {
        bindBody(body);
    }

    @Override
    public void run() {
        guarded((ThrowingRunnable) body());
    }

    @Override
    void fire(Object body, Map<String, Object> formData) {
        guarded((ThrowingRunnable) body);
    }
}
