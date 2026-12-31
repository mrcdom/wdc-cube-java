package br.com.wdc.framework.cube;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;

import br.com.wdc.framework.commons.function.ThrowingConsumer;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.log.Log;

/**
 * The application's confirmations and alerts: one on screen at a time, the others waiting in the order they were asked
 * for. The application makes one, with where its scope goes (a kept prop of its root scope), and its presenters ask
 * through it:
 *
 * <pre>
 * public final Prop&lt;Scope&gt; dialog = keptProp("dialog", null);                        // in the root scope
 * this.dialogs = new Dialogs&lt;Message&gt;(app, this.scope.dialog::set);         // in the root presenter
 *
 * app.getDialogs().confirm(this, Messages.cartRemoveQuestion(name), yes -&gt; { // in a presenter
 *     if (yes) remove(productId);
 * });
 * </pre>
 *
 * <p>
 * The prop is kept ({@link Scope#keptProp}): the dialogs are not part of what a failed navigation gives back. A dialog
 * asked inside a navigation comes once the navigation is accepted ({@link CubeApplication#afterCommit}); one asked in a
 * navigation that fails asks nothing. Ask from an action or a navigation, in the turn of the actions.
 * </p>
 *
 * <p>
 * Asking does not wait: the action that asks ends, and the turn of the actions goes on. The answer comes in a turn of
 * its own, the turn of the event the view sent, guarded as an action of the presenter that asked (a failure reaches its
 * {@code onActionFailure}, and the address is republished), after the dialog has left the screen, so the answer may
 * ask again. A navigation accepted (the user went somewhere else, Back included) takes away unanswered every dialog
 * asked before it, and a presenter released gets no answer. An answer that comes twice (a double click) counts once.
 * </p>
 *
 * <p>
 * Why not {@link CubeApplication#await} in the asking action: the action would hold the turn while the user thinks,
 * with what it read of the screen, and a navigation would have to cancel it in the middle. {@code await} fits a wait
 * that is part of one action's work; a question the user may never answer is a dialog.
 * </p>
 *
 * @param <M> the application's message type, as in {@link ScopeError}
 */
public final class Dialogs<M> {

    private record Entry(AbstractPresenter<?, ?> owner, Scope scope) {
    }

    private final CubeApplication app;

    private static final Log LOG = Log.getLogger(Dialogs.class);

    private final Consumer<Scope> show;

    private final Deque<Entry> queue = new ArrayDeque<>();

    public Dialogs(CubeApplication app, Consumer<Scope> show) {
        this.app = Objects.requireNonNull(app);
        this.show = Objects.requireNonNull(show);
        app.whenPresenterReleased(this::dropAll);
        app.whenNavigationAccepted(this::dropAll);
    }

    /** The dialog on screen, or {@code null}. */
    public Scope current() {
        var first = queue.peekFirst();
        return first != null ? first.scope() : null;
    }

    /** How many dialogs are on screen or waiting. */
    public int size() {
        return queue.size();
    }

    /** Asks {@code owner}'s question, with the view's own title: {@code answer} gets {@code true} for yes. */
    public void confirm(AbstractPresenter<?, ?> owner, M message, ThrowingConsumer<Boolean> answer) {
        confirm(owner, message, null, answer);
    }

    /**
     * Asks {@code owner}'s question: {@code answer} gets {@code true} for yes, {@code false} for no (closed any other way
     * included). A {@code null} {@code title} is the view's own.
     */
    public void confirm(AbstractPresenter<?, ?> owner, M message, M title, ThrowingConsumer<Boolean> answer) {
        Objects.requireNonNull(answer);
        var scope = new ConfirmScope<M>();
        scope.message.put(message);
        scope.title.put(title);
        var entry = new Entry(owner, scope);
        scope.onYes.bind(() -> answered(entry, () -> answer.acceptThrows(true)));
        scope.onNo.bind(() -> answered(entry, () -> answer.acceptThrows(false)));
        enqueue(entry);
    }

    /** Shows {@code owner}'s notice, with the view's own title. */
    public void alert(AbstractPresenter<?, ?> owner, AlertSeverity severity, M message) {
        alert(owner, severity, message, null, null);
    }

    /**
     * Shows {@code owner}'s notice; {@code closed}, when given, runs when the user closes it. A {@code null}
     * {@code title} is the view's own, by the severity.
     */
    public void alert(AbstractPresenter<?, ?> owner, AlertSeverity severity, M message, M title,
            ThrowingRunnable closed) {
        var scope = new AlertScope<M>();
        scope.severity.put(Objects.requireNonNull(severity));
        scope.message.put(message);
        scope.title.put(title);
        var entry = new Entry(owner, scope);
        scope.onClose.bind(() -> answered(entry, closed != null ? closed : ThrowingRunnable.noop()));
        enqueue(entry);
    }

    /** Inside a navigation, once it is accepted: one that fails asks nothing, as it starts no load. */
    private void enqueue(Entry entry) {
        entry.scope().attach(app);
        app.afterCommit(() -> {
            if (entry.owner().isReleased()) {
                return;
            }
            queue.addLast(entry);
            if (queue.size() == 1) {
                show.accept(entry.scope());
            }
        });
    }

    /**
     * The dialog on screen was answered: it leaves, the next one comes, and then its owner gets the answer. If the next
     * one cannot come up, that is the application's unexpected error and the queue is emptied, so no dialog is left on
     * screen that answers nothing; the user's answer still reaches its owner.
     */
    private void answered(Entry entry, ThrowingRunnable answer) {
        if (queue.peekFirst() != entry) {
            return;
        }
        queue.removeFirst();
        try {
            show.accept(current());
        } catch (RuntimeException e) {
            app.alertUnexpectedError(LOG, "Showing the next dialog", e);
            queue.clear();
            try {
                show.accept(null);
            } catch (RuntimeException cleared) {
                if (cleared != e) {
                    e.addSuppressed(cleared);
                }
            }
        }
        if (!entry.owner().isReleased()) {
            entry.owner().guarded(answer);
        }
    }

    /** {@code owner} was released: its dialogs go away unanswered, and the next one of another owner comes. */
    private void dropAll(PresenterBase owner) {
        var shown = queue.peekFirst();
        if (!queue.removeIf(entry -> entry.owner() == owner)) {
            return;
        }
        var next = queue.peekFirst();
        if (next != shown) {
            show.accept(next != null ? next.scope() : null);
        }
    }

    /** The user went somewhere else: what was asked before goes away unanswered. */
    private void dropAll() {
        if (queue.isEmpty()) {
            return;
        }
        queue.clear();
        show.accept(null);
    }
}
