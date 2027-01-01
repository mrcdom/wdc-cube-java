package br.com.wdc.framework.cube;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;

import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.function.ThrowingConsumer;
import br.com.wdc.framework.commons.function.ThrowingSupplier;

/**
 * A call that runs off the turn of the actions — a load from the server — and whose answer comes back in a turn of its
 * own, to the presenter that started it. Made by the presenter ({@code delivery(done, failed)}), usually once, in a
 * field, and started as often as the screen needs:
 * {@code purchases.start(() -> actions.run(new PurchasesPageQuery()...))}.
 *
 * <p>
 * While the call runs, the screen keeps answering: the other actions, Back, another start. The answer is applied as an
 * action is, guarded, one at a time with the others, and only when it is still wanted:
 * </p>
 * <ul>
 * <li>a start inside a navigation runs once the navigation is accepted ({@link CubeApplication#afterCommit}): a
 * navigation that fails starts nothing, and leaves a load on its way before it as it was: its answer is still wanted;</li>
 * <li>a later start, or {@link #cancel}, makes the earlier answers stale: only the last start's answer is applied (the
 * page asked last, not the one that came last); inside a navigation, once it is accepted, and of several starts there
 * only the last one runs its call;</li>
 * <li>once the presenter is released, no answer is applied.</li>
 * </ul>
 * <p>
 * The calls of one application run at most {@link CubeApplication#MAX_DELIVERIES_RUNNING} at a time; the others wait
 * off the turn. Until their answers are applied, the application counts them ({@link CubeApplication#deliveriesPending}):
 * a remote client is told that more is coming, and holds a navigation until they come, so the screen arrives with what
 * it needs. A load the screen does not need to show up — data that completes it — is {@link #complementary()}: it is
 * not counted, the navigation is drawn at once, and its answer comes after, as any change does. It starts as any other,
 * only once the navigation is accepted.
 * </p>
 * <p>
 * A long call can tell how far it got: a delivery made with {@link #reporting} hands its call a {@link Progress}, whose
 * reports go to the presenter as the answer does, each in a turn of the actions, guarded the same way — none for a
 * released presenter, for a start no longer the last, or after the answer. Reports that come faster than their turns
 * are merged: the newest wins. {@link Progress#wanted()} tells the call whether its answer is still wanted, so it can
 * stop early. A report changes nothing in what a navigation waits for: a counted delivery is pending until its answer.
 * </p>
 */
public final class Delivery<T> {

    private final AbstractPresenter<?, ?> owner;
    private final ThrowingConsumer<T> done;
    private final ThrowingConsumer<Exception> failed;
    /** Not counted among the loads a navigation waits for. */
    private boolean complementary;
    /** What gets the call's reports ({@link #reporting}); {@code null} for a delivery that reports nothing. */
    private ThrowingConsumer<Object> progressed;

    /**
     * The token of the last start or cancel asked: a counter that only goes up, never brought back by a failed
     * navigation, so the token of a start it undid is not given again.
     */
    private final AtomicLong asked = new AtomicLong();
    /** The token of the last start or cancel that took effect: at once, or when its navigation was accepted. */
    private long lastStart;
    /** The token of the last start whose answer came: its reports are no longer applied. */
    private long lastAnswered;

    Delivery(AbstractPresenter<?, ?> owner, ThrowingConsumer<T> done, ThrowingConsumer<Exception> failed) {
        this.owner = owner;
        this.done = done;
        this.failed = failed;
    }

    /**
     * Marks the load as one the screen does not wait for: a remote client draws the navigation at once, and the answer
     * after. Called where the delivery is made, before it starts.
     */
    public Delivery<T> complementary() {
        this.complementary = true;
        return this;
    }

    /**
     * Makes the delivery one whose call reports how far it got: {@code progressed} gets each report, in a turn of the
     * actions, as {@code done} gets the answer. Called once, where the delivery is made; started through the
     * {@link Reporting} it answers.
     */
    @SuppressWarnings("unchecked")
    public <P> Reporting<T, P> reporting(ThrowingConsumer<P> progressed) {
        this.progressed = (ThrowingConsumer<Object>) progressed;
        return new Reporting<>(this);
    }

    /**
     * Starts the call; the answer of any earlier start is no longer applied. Inside a navigation, both once it is
     * accepted.
     */
    public void start(ThrowingSupplier<T> call) {
        this.startWith(token -> call);
    }

    private void startWith(LongFunction<ThrowingSupplier<T>> callOf) {
        var counted = !this.complementary;
        this.onceAccepted(token -> owner.app.deliver(callOf.apply(token),
                (value, failure) -> this.answer(token, value, failure), counted));
    }

    /**
     * No answer of the starts so far is applied. Inside a navigation, once it is accepted: one that fails gives up no
     * load, whatever its presenters cancel as they leave.
     */
    public void cancel() {
        this.onceAccepted(token -> {
            // making the earlier starts stale is all it does
        });
    }

    /**
     * Makes the earlier starts stale and runs {@code effect} with the token they give way to: at once, or when the
     * navigation in progress is accepted, unless another start or cancel was asked after this one by then. Nothing on
     * the way back of a failed navigation: what it made asks nothing of what stays, as it leaves.
     */
    private void onceAccepted(LongConsumer effect) {
        if (owner.app.isGoingBack()) {
            return;
        }
        long token = this.asked.incrementAndGet();
        owner.app.afterCommit(() -> {
            synchronized (this) {
                if (token != this.asked.get()) {
                    return;
                }
                this.lastStart = token;
            }
            effect.accept(token);
        });
    }

    /** Called in a turn of the actions. */
    private void answer(long token, T value, Exception failure) {
        synchronized (this) {
            if (token != this.lastStart) {
                return;
            }
            this.lastAnswered = token;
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

    /** Whether a call started with {@code token} is still wanted: the last start, unanswered, its presenter alive. */
    private boolean wanted(long token) {
        synchronized (this) {
            if (token != this.lastStart || token == this.lastAnswered) {
                return false;
            }
        }
        return !owner.isReleased();
    }

    /**
     * A delivery whose call reports how far it got ({@link Delivery#reporting}): made once, in a field, and started as
     * often as the screen needs.
     *
     * @param <T> the answer
     * @param <P> what the call reports
     */
    public static final class Reporting<T, P> {

        private final Delivery<T> delivery;

        Reporting(Delivery<T> delivery) {
            this.delivery = delivery;
        }

        /** As {@link Delivery#complementary()}. */
        public Reporting<T, P> complementary() {
            this.delivery.complementary();
            return this;
        }

        /** Starts the call, which reports through the {@link Progress} it gets; earlier starts are no longer wanted. */
        public void start(Call<T, P> call) {
            this.delivery.startWith(token -> {
                var progress = new Progress<P>(this.delivery, token);
                return () -> call.call(progress);
            });
        }

        /** As {@link Delivery#cancel()}: no answer and no report of the starts so far is applied. */
        public void cancel() {
            this.delivery.cancel();
        }
    }

    /** The call of a {@link Reporting} delivery: it gets where to report, and answers as any call does. */
    @FunctionalInterface
    public interface Call<T, P> {

        T call(Progress<P> progress) throws Exception;
    }

    /**
     * Where a call reports how far it got. A report is applied in a turn of the actions, guarded as the answer is;
     * reports that come before their turn are merged, the newest wins. Safe to use from any thread. It is a
     * {@link ProgressSink}: the call hands it to an action that reports ({@code actions().run(action, progress)}), and
     * the action's reports come here; {@link ProgressSink#from} turns them into what the presenter shows.
     *
     * @param <P> what the call reports
     */
    public static final class Progress<P> implements ProgressSink<P> {

        private final Delivery<?> delivery;
        private final long token;
        /** The newest report not yet applied, and whether a turn to apply it is on its way. */
        private P latest;
        private boolean scheduled;

        Progress(Delivery<?> delivery, long token) {
            this.delivery = delivery;
            this.token = token;
        }

        /**
         * Whether the answer is still wanted: {@code false} once a later start, {@link Delivery#cancel()} or the
         * presenter's release made it stale. A long call checks it and stops early.
         */
        @Override
        public boolean wanted() {
            return this.delivery.wanted(this.token);
        }

        /**
         * Reports {@code value}; it replaces a report not yet applied. Nothing is reported once the call is not wanted.
         */
        @Override
        public void report(P value) {
            if (!this.wanted()) {
                return;
            }
            synchronized (this) {
                this.latest = value;
                if (this.scheduled) {
                    return;
                }
                this.scheduled = true;
            }
            try {
                this.delivery.owner.app.deliverReport(this::apply);
            } catch (RuntimeException | Error notScheduled) {
                // a report that could not be scheduled leaves the next one free to be
                synchronized (this) {
                    this.scheduled = false;
                }
                throw notScheduled;
            }
        }

        /** Called in a turn of the actions. */
        private void apply() {
            P value;
            synchronized (this) {
                value = this.latest;
                this.latest = null;
                this.scheduled = false;
            }
            var owner = this.delivery.owner;
            synchronized (this.delivery) {
                if (this.token != this.delivery.lastStart || this.token == this.delivery.lastAnswered) {
                    return;
                }
            }
            if (owner.isReleased()) {
                return;
            }
            var progressed = this.delivery.progressed;
            owner.guarded(() -> progressed.acceptThrows(value));
        }
    }
}
