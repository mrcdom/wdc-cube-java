package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingConsumer;

/**
 * An action with one value that a remote client fires:
 * {@code public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"));} in the scope,
 * {@code scope.onOpenReceipt.bind(this::onOpenReceipt)} in the presenter. See {@link ScopeEvent}.
 */
public final class EventOf<T> extends ScopeEvent implements ActionOf<T> {

    private ThrowingConsumer<T> body;

    EventOf(Scope owner, int code, FormParam<T> param) {
        super(owner, code, List.of(param));
    }

    /** What the event does, once. */
    public void bind(ThrowingConsumer<T> body) {
        markBound();
        this.body = body;
    }

    @Override
    public void run(T value) {
        guarded(() -> body.acceptThrows(value), value);
    }

    @SuppressWarnings("unchecked")
    @Override
    void fire(Map<String, Object> formData) {
        run((T) read(0, formData));
    }
}
