package br.com.wdc.framework.cube;

import br.com.wdc.framework.commons.log.Log;

import java.util.function.Consumer;

import br.com.wdc.framework.commons.function.ThrowingBiConsumer;
import br.com.wdc.framework.commons.function.ThrowingConsumer;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.function.ThrowingTriConsumer;

/**
 * What every presenter has: the application, its scope (given when it is made) and the guarded actions. The presenter only makes scopes:
 * drawing them, and letting go of what drew them once they leave, is up to the rendering technology.
 * <p>
 * An action is bound once, usually in the constructor, to an event of the scope ({@code scope.onBuy.bind(this::onBuy)}),
 * or made with {@code action(this::buy)} for one no client fires. The guard catches whatever the body did not handle
 * and hands it to {@link CubeApplication#alertUnexpectedError}; at the end, failing or not, the application republishes the address,
 * since the action may have changed what the presenters publish. Expected failures (an invalid item, an offline
 * database) stay in the body, which turns them into messages in the scope. The actions of one application run one at
 * a time ({@link CubeApplication#runAction}).
 * <p>
 * An action a remote client fires is declared by the scope, with its event code and the values it reads from the form
 * data ({@code public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"))}), and the
 * presenter binds it: {@code scope.onOpenReceipt.bind(this::onOpenReceipt)}, guarded as an action is ({@link ScopeEvent}).
 * The scope's skeleton ({@link Scope#skeleton}) dispatches each event to it.
 * <p>
 * The presenter is made with its scope, typed: {@code super(app, new CartScope())}. It is there from the first line of
 * the subclass's constructor, bound to the application (while a navigation runs, its changes go to the navigation's
 * journal), so the actions are bound in any order.
 */
public abstract class AbstractPresenter<A extends CubeApplication, S extends Scope> implements PresenterBase {

    public final A app;

    private volatile boolean released;

    /** The scope this presenter shows, given when it is made: the actions bound with an event code go to it. */
    public final S scope;

    protected AbstractPresenter(A app, S scope) {
        this.app = app;
        this.scope = scope;
        scope.attach(app, this);
    }

    @Override
    public final S scope() {
        return scope;
    }

    /** Asks for a redraw of the scope: for a change inside a value already set, which no prop sees. */
    public void changed() {
        scope.changed();
    }

    // :: Actions

    protected final Action action(ThrowingRunnable fn) {
        return () -> app.runAction(() -> {
            this.guarded(() -> fn.runThrows());
        });
    }

    protected final <T> ActionOf<T> actionOf(ThrowingConsumer<T> fn) {
        return value -> app.runAction(() -> {
            this.guarded(() -> fn.acceptThrows(value));
        });
    }

    protected final <T, U> ActionOf2<T, U> actionOf2(ThrowingBiConsumer<T, U> fn) {
        return (first, second) -> app.runAction(() -> {
            this.guarded(() -> fn.acceptThrows(first, second));
        });
    }

    protected final <T, U, V> ActionOf3<T, U, V> actionOf3(ThrowingTriConsumer<T, U, V> fn) {
        return (first, second, third) -> app.runAction(() -> {
            this.guarded(() -> fn.acceptThrows(first, second, third));
        });
    }

    // :: Calls off the turn of the actions

    /**
     * A call whose answer comes back later, off the turn of the actions ({@link Delivery}): {@code done} gets the
     * answer, {@code failed} the failure, each guarded as an action is.
     */
    protected final <T> Delivery<T> delivery(ThrowingConsumer<T> done, ThrowingConsumer<Exception> failed) {
        return new Delivery<>(this, done, failed);
    }

    /**
     * A call whose answer comes back later ({@link #delivery(ThrowingConsumer, ThrowingConsumer)}); its failure goes to
     * {@link #onActionFailure}, as an action's does.
     */
    protected final <T> Delivery<T> delivery(ThrowingConsumer<T> done) {
        return new Delivery<>(this, done, failure -> {
            throw failure;
        });
    }

    /** Whether the navigation let go of this presenter: an answer that comes after it is not applied. */
    public final boolean isReleased() {
        return this.released;
    }

    /**
     * The navigation let go of this presenter: what it bound to its own scope's events is let go too, so a scope that
     * outlives it (one the application keeps, as the root's) is bound by the next presenter made with it. The events of
     * its segments and rows are not: they go with it, and run nothing for a released presenter.
     */
    final void markReleased() {
        this.released = true;
        for (var event : this.scope.events()) {
            event.unbind();
        }
    }

    /**
     * Runs {@code body} as an action does, in the turn of the actions it is called in: a failure it does not handle goes
     * to {@link #onActionFailure}, and the address is republished whatever happened. Nothing runs for a released
     * presenter (an action kept in a field and called after the navigation that let it go).
     */
    final void guarded(ThrowingRunnable body) {
        if (this.released) {
            Log.getLogger(getClass()).debug("An action of a released presenter: nothing runs");
            return;
        }
        try {
            body.runThrows();
        } catch (Exception caught) {
            this.onActionFailure(caught);
        } finally {
            this.afterAction();
        }
    }

    /** A failure the action did not handle. */
    protected void onActionFailure(Exception caught) {
        app.alertUnexpectedError(Log.getLogger(getClass()), "During an action of " + getClass().getSimpleName(), caught);
    }

    private void afterAction() {
        app.updateHistory();
    }
}
