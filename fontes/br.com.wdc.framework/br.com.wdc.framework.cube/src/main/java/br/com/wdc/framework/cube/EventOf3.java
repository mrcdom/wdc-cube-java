package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingTriConsumer;

/**
 * An action with three values that a remote client fires:
 * {@code public final EventOf3<Long, Integer, String> onModify = eventOf3(3, FormParam.asLong("p.id"), FormParam.asInt("p.qty"), FormParam.asString("p.note"));}
 * in the scope, {@code scope.onModify.bind(this::onModify)} in the presenter. See {@link ScopeEvent}.
 */
public final class EventOf3<T, U, V> extends ScopeEvent implements ActionOf3<T, U, V> {

    EventOf3(Scope owner, int code, FormParam<T> first, FormParam<U> second, FormParam<V> third) {
        super(owner, code, List.of(first, second, third));
    }

    /**
     * Marks it as fired by a remote view without the user ({@link #isSilent()}):
     * {@code eventOf(3, FormParam.asInt("p.capacity")).silent()}.
     */
    public EventOf3<T, U, V> silent() {
        markSilent();
        return this;
    }

    /** What the event does, once. */
    public void bind(ThrowingTriConsumer<T, U, V> body) {
        bindBody(body);
    }

    @Override
    public void run(T first, U second, V third) {
        call(body(), first, second, third);
    }

    @SuppressWarnings("unchecked")
    @Override
    void fire(Object body, Map<String, Object> formData) {
        call(body, (T) read(0, formData), (U) read(1, formData), (V) read(2, formData));
    }

    @SuppressWarnings("unchecked")
    private void call(Object body, T first, U second, V third) {
        var typed = (ThrowingTriConsumer<T, U, V>) body;
        guarded(typed == null ? null : () -> typed.acceptThrows(first, second, third));
    }
}
