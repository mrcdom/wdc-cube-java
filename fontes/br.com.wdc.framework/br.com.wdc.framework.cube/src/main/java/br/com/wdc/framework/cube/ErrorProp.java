package br.com.wdc.framework.cube;

/**
 * The error a scope shows: a {@link Prop} of a {@link ScopeError}, {@code null} while there is none. The scope makes
 * it with {@code errorProp("error")}, and the presenter sets it with the code and the message together:
 *
 * <pre>
 * public final ErrorProp&lt;Message&gt; error = errorProp("error");         // in the scope
 *
 * this.scope.error.set(1, Messages.errorCartUnavailable());   // in the presenter
 * this.scope.error.clear();
 * </pre>
 *
 * It is a prop like any other: it asks for the redraw only when the error changes, a failed navigation gives it back,
 * and a remote client gets it as {@code "error": {"code": 1, "message": ...}}, or {@code null}.
 *
 * @param <M> the type of the message
 */
public final class ErrorProp<M> extends Prop<ScopeError<M>> {

    ErrorProp(Scope owner, String name) {
        super(owner, name, null, false);
    }

    /** Shows the error {@code code} with its {@code message}. */
    public void set(int code, M message) {
        set(new ScopeError<>(code, message));
    }

    /** Shows no error. */
    public void clear() {
        set(null);
    }

    /** Whether an error is shown. */
    public boolean isSet() {
        return get() != null;
    }

    /** The code of the error shown, or 0 when there is none. */
    public int code() {
        var error = get();
        return error != null ? error.code() : 0;
    }

    /** The message of the error shown, or {@code null} when there is none. */
    public M message() {
        var error = get();
        return error != null ? error.message() : null;
    }
}
