package br.com.wdc.framework.cube;

/**
 * A notice the user closes: shown by {@link Dialogs#alert}. A remote view sends {@link #onClose} when it is closed, by
 * its button or any other way.
 *
 * @param <M> the application's message type, as in {@link ScopeError}
 */
public final class AlertScope<M> extends Scope {

    public static final String CLASS_ID = "a84f2b6c03d9";

    /** How it reads: the view picks its icon and colour from it. */
    public final Prop<AlertSeverity> severity = sealedProp("severity");
    /** The title; {@code null} for the view's own, by the severity. */
    public final Prop<M> title = sealedProp("title");
    /** What it says. */
    public final Prop<M> message = sealedProp("message");

    /** The user closed it. */
    public final Event onClose = event(1);

    /** Made by {@link Dialogs}, which sets what it says. */
    AlertScope() {
    }
}
