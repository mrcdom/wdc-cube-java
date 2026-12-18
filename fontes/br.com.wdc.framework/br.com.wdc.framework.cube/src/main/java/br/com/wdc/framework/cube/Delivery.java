package br.com.wdc.framework.cube;

import br.com.wdc.framework.commons.function.ThrowingConsumer;
import br.com.wdc.framework.commons.function.ThrowingSupplier;

/**
 * A call that runs off the turn of the actions — a load from the server — and whose answer comes back in a turn of its
 * own, to the presenter that started it. Made by the presenter ({@code delivery(done, failed)}), usually once, in a
 * field, and started as often as the screen needs: {@code purchases.start(() -> new PurchasesPageQuery()...run(session))}.
 *
 * <p>
 * While the call runs, the screen keeps answering: the other actions, Back, another start. The answer is applied as an
 * action is, guarded, one at a time with the others, and only when it is still wanted:
 * </p>
 * <ul>
 * <li>a start inside a navigation runs once the navigation is accepted ({@link CubeApplication#afterCommit}): a
 * navigation that fails starts nothing;</li>
 * <li>a later start, or {@link #cancel}, makes the earlier answers stale: only the last start's answer is applied (the
 * page asked last, not the one that came last);</li>
 * <li>once the presenter is released, no answer is applied.</li>
 * </ul>
 * <p>
 * The calls of one application run at most {@link CubeApplication#MAX_DELIVERIES_RUNNING} at a time; the others wait
 * off the turn. Until their answers are applied, the application counts them ({@link CubeApplication#deliveriesPending}):
 * a remote client is told that more is coming.
 * </p>
 */
public final class Delivery<T> {

    private final AbstractPresenter<?, ?> owner;
    private final ThrowingConsumer<T> done;
    private final ThrowingConsumer<Exception> failed;

    /** The token of the last start: a counter that only goes up, never brought back by a failed navigation. */
    private long lastStart;

    Delivery(AbstractPresenter<?, ?> owner, ThrowingConsumer<T> done, ThrowingConsumer<Exception> failed) {
        this.owner = owner;
        this.done = done;
        this.failed = failed;
    }

    /** Starts the call; the answer of any earlier start is no longer applied. */
    public void start(ThrowingSupplier<T> call) {
        long token;
        synchronized (this) {
            token = ++this.lastStart;
        }
        owner.app.afterCommit(() -> owner.app.deliver(call, (value, failure) -> this.answer(token, value, failure)));
    }

    /** No answer of the starts so far is applied. */
    public synchronized void cancel() {
        this.lastStart++;
    }

    /** Called in a turn of the actions. */
    private void answer(long token, T value, Exception failure) {
        synchronized (this) {
            if (token != this.lastStart) {
                return;
            }
        }
        if (owner.isReleased()) {
            return;
        }
        if (failure == null) {
            owner.guarded(() -> done.acceptThrows(value));
        } else {
            owner.guarded(() -> failed.acceptThrows(failure));
        }
    }
}
