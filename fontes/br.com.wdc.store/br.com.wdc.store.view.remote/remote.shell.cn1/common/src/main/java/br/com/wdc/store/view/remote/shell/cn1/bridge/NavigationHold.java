package br.com.wdc.store.view.remote.shell.cn1.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The hold of a navigation whose loads are pending (docs/bridge-skeleton-protocol.md §9.3), on the EDT: a navigation's
 * message that says more is coming ({@code uri} with {@code "pending": true}) is held, with every message after it,
 * until one comes without {@code "pending": true} or {@link #LIMIT_MS} pass; then they are applied in order, in one EDT
 * task, so the shell draws once. A message with {@code "pending": true} and no {@code uri} is applied at once.
 *
 * @param <M> a message as the session applies it
 */
final class NavigationHold<M> {

    /** The longest a navigation's message is held while the loads it started are pending. */
    static final long LIMIT_MS = 1000L;

    /** Runs a task on the EDT after a delay. */
    interface Scheduler {
        /** @return what cancels the task */
        Runnable schedule(Runnable onEdt, long delayMs);
    }

    private final Scheduler scheduler;
    private final Consumer<M> apply;
    /** The messages held, in the order received; empty when nothing is. */
    private final List<M> held = new ArrayList<>();
    /** Counts the holds: the end of a hold's time lets go only of that hold. */
    private long holdNumber;
    private Runnable cancelTimer;

    NavigationHold(Scheduler scheduler, Consumer<M> apply) {
        this.scheduler = scheduler;
        this.apply = apply;
    }

    /** Whether a message says loads are still on their way ({@code "pending": true}). */
    static boolean isPending(Map<String, Object> message) {
        Object pending = message.get("pending");
        return pending != null && "true".equals(pending.toString());
    }

    /** Whether a message is a navigation's: it carries the address ({@code uri}). */
    static boolean isNavigation(Map<String, Object> message) {
        return message.get("uri") != null;
    }

    /** A message from the host: applied now, or held. */
    void offer(M message, boolean pending, boolean navigation) {
        if (!held.isEmpty()) {
            held.add(message);
            if (!pending) {
                release();
            }
        } else if (pending && navigation) {
            held.add(message);
            final long hold = ++holdNumber;
            cancelTimer = scheduler.schedule(new Runnable() {
                @Override
                public void run() {
                    if (hold == holdNumber) {
                        release();
                    }
                }
            }, LIMIT_MS);
        } else {
            apply.accept(message);
        }
    }

    /** Applies what is held, in order. */
    void release() {
        stopTimer();
        List<M> out = new ArrayList<>(held);
        held.clear();
        for (M message : out) {
            apply.accept(message);
        }
    }

    /** Forgets what is held. */
    void drop() {
        stopTimer();
        held.clear();
    }

    boolean isHolding() {
        return !held.isEmpty();
    }

    private void stopTimer() {
        holdNumber++;
        if (cancelTimer != null) {
            cancelTimer.run();
            cancelTimer = null;
        }
    }
}
