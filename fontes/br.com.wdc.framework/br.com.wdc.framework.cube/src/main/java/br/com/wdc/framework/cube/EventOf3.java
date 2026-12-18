package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingTriConsumer;

/**
 * An action with three values that a remote client fires:
 * {@code public final EventOf3<Long, Integer, String> onModify = eventOf3(3, FormParam.asLong("p.id"), FormParam.asInteger("p.qty"), FormParam.asString("p.note"));}
 * in the scope, {@code scope.onModify.bind(this::onModify)} in the presenter. See {@link ScopeEvent}.
 */
public final class EventOf3<T, U, V> extends ScopeEvent implements ActionOf3<T, U, V> {

    private ThrowingTriConsumer<T, U, V> body;

    EventOf3(Scope owner, int code, FormParam<T> first, FormParam<U> second, FormParam<V> third) {
        super(owner, code, List.of(first, second, third));
    }

    /** What the event does, once. */
    public void bind(ThrowingTriConsumer<T, U, V> body) {
        markBound();
        this.body = body;
    }

    @Override
    public void run(T first, U second, V third) {
        guarded(() -> body.acceptThrows(first, second, third), first + ", " + second + ", " + third);
    }

    @SuppressWarnings("unchecked")
    @Override
    void fire(Map<String, Object> formData) {
        run((T) read(0, formData), (U) read(1, formData), (V) read(2, formData));
    }
}
