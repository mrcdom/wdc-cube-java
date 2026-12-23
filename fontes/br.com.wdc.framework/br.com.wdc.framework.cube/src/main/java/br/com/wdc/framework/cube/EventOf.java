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

    EventOf(Scope owner, int code, FormParam<T> param) {
        super(owner, code, List.of(param));
    }

    /**
     * Marks it as fired by a remote view without the user ({@link #isSilent()}):
     * {@code eventOf(3, FormParam.asInt("p.capacity")).silent()}.
     */
    public EventOf<T> silent() {
        markSilent();
        return this;
    }

    /** What the event does, once. */
    public void bind(ThrowingConsumer<T> body) {
        bindBody(body);
    }

    @Override
    public void run(T value) {
        call(body(), value);
    }

    @SuppressWarnings("unchecked")
    @Override
    void fire(Object body, Map<String, Object> formData) {
        call(body, (T) read(0, formData));
    }

    @SuppressWarnings("unchecked")
    private void call(Object body, T value) {
        var typed = (ThrowingConsumer<T>) body;
        guarded(typed == null ? null : () -> typed.acceptThrows(value));
    }
}
