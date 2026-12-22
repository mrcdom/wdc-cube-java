package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.log.Log;

/**
 * An action of a scope that a remote client fires ({@link Event}, {@link EventOf}, {@link EventOf2}, {@link EventOf3}): the scope declares
 * it in its field, with its event code and the values it reads from the form data, and the presenter binds it to what
 * it does ({@code scope.onOpenReceipt.bind(this::onOpenReceipt)}). The declaration is the whole contract with the client,
 * and the clients' side is generated from it. For the view it is an action as any other: {@code run(...)}.
 * <p>
 * It runs guarded, in a turn of the actions of the application its scope belongs to ({@link CubeApplication#runExclusively}):
 * a failure the body did not handle goes to {@link CubeApplication#alertUnexpectedError}, and at the end, failing or
 * not, the application republishes the address, since the action may have changed what the presenters publish. The
 * application is found when the action runs, up the scope's owners: a segment or a row may be bound before it is set
 * into a prop.
 */
public abstract class ScopeEvent {

    private final Scope owner;

    private final int code;

    private final List<FormParam<?>> params;

    private boolean bound;

    ScopeEvent(Scope owner, int code, List<FormParam<?>> params) {
        this.owner = owner;
        this.code = code;
        this.params = List.copyOf(params);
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

    /** Whether a presenter bound it: one no presenter bound does nothing but leave a trace. */
    public final boolean isBound() {
        return bound;
    }

    /** Carries out the event a remote client fired, with the values the form data holds. */
    final void dispatch(Map<String, Object> formData) {
        if (!bound) {
            throw new ClientInputException("eventCode(" + code + ") of " + owner.getClass().getSimpleName()
                    + " is not bound");
        }
        fire(formData);
    }

    abstract void fire(Map<String, Object> formData);

    final Object read(int index, Map<String, Object> formData) {
        return params.get(index).read(formData, owner.application());
    }

    final void markBound() {
        if (bound) {
            throw new IllegalStateException(owner.getClass().getSimpleName() + ": the event code " + code
                    + " is bound twice");
        }
        bound = true;
    }

    /**
     * Runs the bound body in a turn of the actions, guarded as an action of the presenter that holds the scope
     * ({@link AbstractPresenter#onActionFailure}); an event no presenter bound leaves a trace.
     */
    final void guarded(ThrowingRunnable body, Object values) {
        if (!bound) {
            Log.getLogger(ScopeEvent.class).debug("{}: event code {} not bound ({})",
                    owner.getClass().getSimpleName(), code, values);
            return;
        }
        var app = owner.application();
        if (app == null) {
            throw new IllegalStateException(owner.getClass().getSimpleName() + ": the event code " + code
                    + " ran in a scope no presenter holds");
        }
        var presenter = owner.presenter();
        app.runExclusively(() -> {
            if (presenter != null) {
                presenter.guarded(body);
                return;
            }
            try {
                body.runThrows();
            } catch (Exception caught) {
                app.alertUnexpectedError("During the event " + code + " of " + owner.getClass().getSimpleName(),
                        caught);
            } finally {
                app.updateHistory();
            }
        });
    }
}
