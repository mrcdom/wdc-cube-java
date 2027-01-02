package br.com.wdc.framework.cube;

import br.com.wdc.framework.commons.log.Log;

import java.util.ArrayList;
import java.util.List;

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
 * The scope dispatches each event a remote client fires to it ({@link Scope#dispatch}).
 * <p>
 * The presenter is made with its scope, typed: {@code super(app, new CartScope())}. It is there from the first line of
 * the subclass's constructor, bound to the application (while a navigation runs, its changes go to the navigation's
 * journal), so the actions are bound in any order.
 */
public abstract class AbstractPresenter<A extends CubeApplication, S extends Scope> implements PresenterBase {

    public final A app;

    private volatile boolean released;

    /** What this presenter put on its scope that goes when it is released ({@link #formChecks}). */
    private final List<Runnable> onRelease = new ArrayList<>();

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

    // :: The presenter's own state

    /**
     * What this presenter keeps for itself and no view reads (the tabs it holds, the record as the server answered it,
     * who it tells of a change), with no value to begin with: {@code private final Prop<CustomerRow> row =
     * state("row");}. See {@link #state(String, Object)}.
     */
    protected final <T> Prop<T> state(String name) {
        return this.state(name, null);
    }

    /**
     * What this presenter keeps for itself and no view reads, in a field of its own:
     * {@code private final Prop<Map<Tab, TabPresenter>> tabs = state("tabs", Map.of());}. A navigation that fails takes
     * it back, as it does a prop of the scope, where a plain field would keep what the navigation left. It is no part
     * of the scope: it goes to no client, a change to it draws nothing, and it may hold anything. The name is the
     * field's, for the messages.
     */
    protected final <T> Prop<T> state(String name, T initial) {
        return Prop.state(this.scope, this.scope.named(name), initial);
    }

    // :: Forms

    /**
     * The checks of this presenter's form ({@link FormChecks}), over its scope: what it follows of the fields goes
     * when the presenter is released, also when the scope outlives it.
     */
    protected final <M> FormChecks<M> formChecks() {
        return new FormChecks<>(this.scope, this.onRelease::add);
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
        for (var undo : this.onRelease) {
            undo.run();
        }
        this.onRelease.clear();
        for (var event : this.scope.events()) {
            if (!(event instanceof FieldProp.FieldEvent)) {
                event.unbind();
            }
        }
        for (var field : this.scope.fields()) {
            field.unbind();
        }
    }

    // :: Children

    /**
     * The children alive ({@link ChildPresenter}), in the order they were made: made with the first child and let
     * go with the last, so a presenter with none pays for no list, no lock and no copy. Read and changed holding the presenter's lock.
     */
    private volatile List<ChildPresenter<?, ?, ?>> children;

    /** {@code child} was made under this presenter: it is released with it, unless let go first. */
    final void adopt(ChildPresenter<?, ?, ?> child) {
        synchronized (this) {
            if (this.released) {
                throw new IllegalStateException(getClass().getSimpleName() + " was released: it takes no child "
                        + child.getClass()
                                .getSimpleName());
            }
            if (this.children == null) {
                this.children = new ArrayList<>();
            }
            this.children.add(child);
        }
    }

    /** The children alive, in the order they were made; empty for a presenter that never made one. */
    final List<ChildPresenter<?, ?, ?>> children() {
        if (this.children == null) {
            return List.of();
        }
        synchronized (this) {
            return this.children == null ? List.of() : List.copyOf(this.children);
        }
    }

    /**
     * Lets go of {@code child}, one this presenter made and no longer shows (a tab the user left, a panel closed): it is
     * released with the children it made in turn, and nothing it bound runs again. Inside a navigation it is let go once
     * the navigation is accepted ({@link CubeApplication#afterCommit}), so a navigation that fails finds it as it was;
     * at once otherwise. A child is released without this call too, when this presenter is.
     *
     * @throws IllegalArgumentException for a child of another presenter
     */
    protected final void releaseChild(ChildPresenter<?, ?, ?> child) {
        if (child.owner != this) {
            throw new IllegalArgumentException(child.getClass()
                    .getSimpleName() + " is not a child of " + getClass().getSimpleName());
        }
        this.app.afterCommit(child::leave);
    }

    /**
     * This presenter leaves, whoever let it go (a navigation, the application's release, its owner, the undo of a
     * failed navigation): its events are let go, its children leave, last made first, then its own {@link #release()}
     * runs, and the application is told ({@link Dialogs} takes away what it asked). Once only; a failure of
     * {@code release()} is logged, and the others still leave.
     */
    final void leave() {
        synchronized (this) {
            if (this.released) {
                return;
            }
            this.markReleased();
        }
        if (this instanceof ChildPresenter<?, ?, ?> child) {
            child.owner.forget(child);
        }
        var leaving = this.children();
        for (int i = leaving.size() - 1; i >= 0; i--) {
            leaving.get(i)
                    .leave();
        }
        try {
            this.release();
        } catch (Exception caught) {
            Log.getLogger(getClass())
                    .error("Releasing " + getClass().getSimpleName() + ": " + caught.getMessage());
        }
        this.app.presenterReleased(this);
    }

    final void forget(ChildPresenter<?, ?, ?> child) {
        synchronized (this) {
            if (this.children != null) {
                this.children.remove(child);
                if (this.children.isEmpty()) {
                    // as before the first one: a failed navigation that made it leaves nothing behind
                    this.children = null;
                }
            }
        }
    }

    /**
     * The derived state of this presenter's children, each with its own children first, then its own: an owner that
     * computes from what its children computed finds it done. A failure of one is logged, and the others still compute.
     */
    final void commitComputedStateWithChildren() {
        if (this.children != null) {
            for (var child : this.children()) {
                child.commitComputedStateWithChildren();
            }
        }
        try {
            this.commitComputedState();
        } catch (Exception caught) {
            Log.getLogger(getClass())
                    .error("commitComputedState of " + getClass().getSimpleName() + ": " + caught.getMessage());
        }
    }

    /**
     * Runs {@code body} as an action does, in the turn of the actions it is called in: a failure it does not handle goes
     * to {@link #onActionFailure}, and the address is republished whatever happened (inside a navigation, by the
     * navigation when it ends: {@link CubeApplication#actionEnded}). Nothing runs for a released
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
            this.app.actionEnded();
        }
    }

    /** A failure the action did not handle. */
    protected void onActionFailure(Exception caught) {
        app.alertUnexpectedError(Log.getLogger(getClass()), "During an action of " + getClass().getSimpleName(), caught);
    }
}
