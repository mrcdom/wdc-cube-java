package br.com.wdc.framework.cube;

/**
 * A question to the user, answered yes or no: shown by {@link Dialogs#confirm}. A remote view sends {@link #onYes} or
 * {@link #onNo}; closing it any other way is no.
 *
 * @param <M> the application's message type, as in {@link ScopeError}
 */
public final class ConfirmScope<M> extends Scope {

    public static final String CLASS_ID = "5d1c8e3a9f27";

    /** The title; {@code null} for the view's own. */
    public final Prop<M> title = sealedProp("title");
    /** What is asked. */
    public final Prop<M> message = sealedProp("message");

    /** The answer is yes. */
    public final Event onYes = event(1);
    /** The answer is no. */
    public final Event onNo = event(2);

    /** Made by {@link Dialogs}, which sets what it asks. */
    ConfirmScope() {
    }
}
