package br.com.wdc.framework.cube;

import java.util.function.Consumer;

import br.com.wdc.framework.commons.function.ThrowingBiConsumer;
import br.com.wdc.framework.commons.function.ThrowingConsumer;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.function.ThrowingTriConsumer;

/**
 * What every presenter has: the application, its scope (given when it is made) and the guarded actions. The presenter only makes scopes:
 * drawing them, and letting go of what drew them once they leave, is up to the rendering technology.
 * <p>
 * An action is bound once, usually in the constructor, into a field of the scope
 * ({@code scope.onBuy = action(this::buy)}). The guard catches whatever the body did not handle and hands it to
 * {@link CubeApplication#alertUnexpectedError}; at the end, failing or not, the application republishes the address,
 * since the action may have changed what the presenters publish. Expected failures (an invalid item, an offline
 * database) stay in the body, which turns them into messages in the scope. The actions of one application run one at
 * a time ({@link CubeApplication#runExclusively}).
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
        scope.attach(app);
    }

    @Override
    public final S scope() {
        return scope;
    }

    /** Asks for a redraw of the scope: for a change inside a value already set, which no prop sees. */
    public void update() {
        scope.update();
    }

    // :: Actions

    protected final Action action(ThrowingRunnable fn) {
        return () -> app.runExclusively(() -> {
            try {
                fn.runThrows();
            } catch (Exception caught) {
                this.onActionFailure(caught);
            }
            this.afterAction();
        });
    }

    protected final <T> ActionOf<T> actionOf(ThrowingConsumer<T> fn) {
        return value -> app.runExclusively(() -> {
            try {
                fn.acceptThrows(value);
            } catch (Exception caught) {
                this.onActionFailure(caught);
            }
            this.afterAction();
        });
    }

    protected final <T, U> ActionOf2<T, U> actionOf2(ThrowingBiConsumer<T, U> fn) {
        return (first, second) -> app.runExclusively(() -> {
            try {
                fn.acceptThrows(first, second);
            } catch (Exception caught) {
                this.onActionFailure(caught);
            }
            this.afterAction();
        });
    }

    protected final <T, U, V> ActionOf3<T, U, V> actionOf3(ThrowingTriConsumer<T, U, V> fn) {
        return (first, second, third) -> app.runExclusively(() -> {
            try {
                fn.acceptThrows(first, second, third);
            } catch (Exception caught) {
                this.onActionFailure(caught);
            }
            this.afterAction();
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

    /** Whether the navigation let go of this presenter: an answer that comes after it is not applied. */
    public final boolean isReleased() {
        return this.released;
    }

    final void markReleased() {
        this.released = true;
    }

    /** Runs {@code body} in a turn of the actions, as an action does: guarded, then the address republished. */
    final void guarded(ThrowingRunnable body) {
        try {
            body.runThrows();
        } catch (Exception caught) {
            this.onActionFailure(caught);
        }
        this.afterAction();
    }

    /** A failure the action did not handle. */
    protected void onActionFailure(Exception caught) {
        app.alertUnexpectedError("During an action of " + getClass().getSimpleName(), caught);
    }

    private void afterAction() {
        app.updateHistory();
    }
}
