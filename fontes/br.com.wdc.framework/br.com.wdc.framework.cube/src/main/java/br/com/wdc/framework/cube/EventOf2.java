package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingBiConsumer;

/**
 * An action with two values that a remote client fires:
 * {@code public final EventOf2<Long, Integer> onModify = eventOf2(2, FormParam.asLong("p.id"), FormParam.asInteger("p.qty"));}
 * in the scope, {@code scope.onModify.bind(this::onModify)} in the presenter. See {@link ScopeEvent}.
 */
public final class EventOf2<T, U> extends ScopeEvent implements ActionOf2<T, U> {

    private ThrowingBiConsumer<T, U> body;

    EventOf2(Scope owner, int code, FormParam<T> first, FormParam<U> second) {
        super(owner, code, List.of(first, second));
    }

    /** What the event does, once. */
    public void bind(ThrowingBiConsumer<T, U> body) {
        markBound();
        this.body = body;
    }

    @Override
    public void run(T first, U second) {
        guarded(() -> body.acceptThrows(first, second), first + ", " + second);
    }

    @SuppressWarnings("unchecked")
    @Override
    void fire(Map<String, Object> formData) {
        run((T) read(0, formData), (U) read(1, formData));
    }
}
