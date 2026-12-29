package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.log.Log;

/**
 * An action of a scope that a remote client fires ({@link Event}, {@link EventOf}, {@link EventOf2}, {@link EventOf3}): the scope declares
 * it in its field, with its event code and the values it reads from the form data, and the presenter binds it to what
 * it does ({@code scope.onOpenReceipt.bind(this::onOpenReceipt)}). The declaration is the whole contract with the client,
 * and the clients' side is generated from it. For the view it is an action as any other: {@code run(...)}.
 * <p>
 * It runs guarded, in a turn of the actions of the application its scope belongs to ({@link CubeApplication#runAction}):
 * a failure the body did not handle goes to {@link CubeApplication#alertUnexpectedError}, and at the end, failing or
 * not, the application republishes the address, since the action may have changed what the presenters publish. The
 * application is found when the action runs, up the scope's owners: a segment or a row may be bound before it is set
 * into a prop.
 */
public abstract class ScopeEvent {

    private final Scope owner;

    private final int code;

    private final List<FormParam<?>> params;

    /** Whether a remote view fires it without the user: given by the scope's declaration, and never changed. */
    private final boolean silent;

    /** What the event does, as its subclass types it; {@code null} while no presenter binds it. Read once per use. */
    private volatile Object body;

    ScopeEvent(Scope owner, int code, List<FormParam<?>> params, boolean silent) {
        this.owner = owner;
        this.code = code;
        this.params = List.copyOf(params);
        this.silent = silent;
    }

    /** The event code, unique in the scope. */
    public final int code() {
        return code;
    }

    /** The form data names the action reads, in the order it takes them. */
    public final List<String> params() {
        return params.stream().map(FormParam::name).toList();
    }

    /** The values it reads from the form data, in order: each with its name and whether the client ciphers it. */
    public final List<FormParam<?>> formParams() {
        return params;
    }

    /**
     * Whether a remote view fires it without the user (declared with {@code silentEventOf(...)}): what the view measured, as
     * how many rows fit. It goes as any other, but the page does not show itself busy waiting for its answer.
     */
    public final boolean isSilent() {
        return silent;
    }

    /** Whether a presenter bound it: one no presenter bound does nothing but leave a trace. */
    public final boolean isBound() {
        return body != null;
    }

    /**
     * Carries out the event a remote client fired, with the values the form data holds.
     *
     * @throws ClientInputException when no presenter binds it: none did yet, or the one that did was released
     */
    final void dispatch(Map<String, Object> formData) {
        var current = this.body;
        if (current == null) {
            throw new ClientInputException(owner.getClass().getSimpleName() + ": event code " + code + " is not bound");
        }
        fire(current, formData);
    }

    /** Reads the values from the form data and runs {@code body} with them ({@link #guarded}). */
    abstract void fire(Object body, Map<String, Object> formData);

    final Object read(int index, Map<String, Object> formData) {
        return params.get(index).read(formData, owner.application());
    }

    /** The body bound now, as its subclass binds it; {@code null} when none. */
    final Object body() {
        return body;
    }

    final synchronized void bindBody(Object body) {
        if (this.body != null) {
            throw new IllegalStateException(owner.getClass().getSimpleName() + ": event code " + code + " is bound twice");
        }
        this.body = Objects.requireNonNull(body, "body");
    }

    /**
     * The presenter that bound it was released: the next one made with the same scope (one the application keeps, as
     * the root's) binds it again.
     */
    final synchronized void unbind() {
        this.body = null;
    }

    /**
     * Runs {@code call} in a turn of the actions, guarded as an action of the presenter that holds the scope
     * ({@link AbstractPresenter#onActionFailure}). A {@code null} call, of an event no presenter binds, leaves a trace
     * without the values, which may be a password. A presenter released by the time the turn comes runs nothing: the
     * click was on a screen that is gone.
     */
    final void guarded(ThrowingRunnable call) {
        if (call == null) {
            Log.getLogger(ScopeEvent.class).debug("{}: event code {} not bound", owner.getClass().getSimpleName(), code);
            return;
        }
        guarded(owner, owner.getClass().getSimpleName() + ": event code " + code, call);
    }

    /**
     * Runs {@code call} in a turn of the actions of {@code owner}'s application, guarded as an action of the presenter
     * that holds it; {@code what} names it in a message (an event, a field).
     */
    static void guarded(Scope owner, String what, ThrowingRunnable call) {
        var app = owner.application();
        if (app == null) {
            throw new IllegalStateException(what + " ran in a scope no presenter holds");
        }
        var presenter = owner.presenter();
        app.runAction(() -> {
            if (presenter != null) {
                if (!presenter.isReleased()) {
                    presenter.guarded(call);
                }
                return;
            }
            try {
                call.runThrows();
            } catch (Exception caught) {
                app.alertUnexpectedError(Log.getLogger(owner.getClass()), "During " + what, caught);
            } finally {
                app.updateHistory();
            }
        });
    }
}
