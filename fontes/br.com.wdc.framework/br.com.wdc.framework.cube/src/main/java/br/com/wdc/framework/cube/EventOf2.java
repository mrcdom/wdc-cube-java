package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingBiConsumer;

/**
 * An action with two values that a remote client fires:
 * {@code public final EventOf2<Long, Integer> onModify = eventOf2(2, FormParam.asLong("p.id"), FormParam.asInt("p.qty"));}
 * in the scope, {@code scope.onModify.bind(this::onModify)} in the presenter. See {@link ScopeEvent}.
 */
public final class EventOf2<T, U> extends ScopeEvent implements ActionOf2<T, U> {

    EventOf2(Scope owner, int code, FormParam<T> first, FormParam<U> second) {
        super(owner, code, List.of(first, second));
    }

    /**
     * Marks it as fired by a remote view without the user ({@link #isSilent()}):
     * {@code eventOf(3, FormParam.asInt("p.capacity")).silent()}.
     */
    public EventOf2<T, U> silent() {
        markSilent();
        return this;
    }

    /** What the event does, once. */
    public void bind(ThrowingBiConsumer<T, U> body) {
        bindBody(body);
    }

    @Override
    public void run(T first, U second) {
        call(body(), first, second);
    }

    @SuppressWarnings("unchecked")
    @Override
    void fire(Object body, Map<String, Object> formData) {
        call(body, (T) read(0, formData), (U) read(1, formData));
    }

    @SuppressWarnings("unchecked")
    private void call(Object body, T first, U second) {
        var typed = (ThrowingBiConsumer<T, U>) body;
        guarded(typed == null ? null : () -> typed.acceptThrows(first, second));
    }
}
