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

    /**
     * Marks it as fired by a remote view without the user ({@link #isSilent()}):
     * {@code eventOf(3, FormParam.asInt("p.capacity")).silent()}.
     */
    public Event silent() {
        markSilent();
        return this;
    }

    /** Whether the body runs as it comes, outside the turn of the actions ({@link #bindUnguarded}). */
    private volatile boolean unguarded;

    /** What the event does, once. */
    public void bind(ThrowingRunnable body) {
        bindBody(body);
        this.unguarded = false;
    }

    /**
     * What the event does, once, with no guard: it runs as it comes, outside the turn of the actions, and does not
     * publish the address again. For what is no step of the user's — a remote view's keep-alive, which must not wait
     * for a slow action. The body touches nothing the actions touch.
     */
    public void bindUnguarded(ThrowingRunnable body) {
        bindBody(body);
        this.unguarded = true;
    }

    @Override
    public void run() {
        fire(body(), Map.of());
    }

    @Override
    void fire(Object body, Map<String, Object> formData) {
        if (this.unguarded && body != null) {
            try {
                ((ThrowingRunnable) body).runThrows();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return;
        }
        guarded((ThrowingRunnable) body);
    }
}
