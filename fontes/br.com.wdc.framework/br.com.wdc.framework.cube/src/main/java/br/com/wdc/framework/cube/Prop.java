package br.com.wdc.framework.cube;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An observed field of a {@link Scope}. {@link #set} keeps the value and, only when it changed
 * ({@link Objects#equals}), tells its scope, which asks for the redraw.
 *
 * <p>
 * A value is kept as it was given: a list, a set or a map is copied, unmodifiable, when it is set. Changing it in place
 * is refused through {@link #get}, and does not reach the prop through the reference it was set from; a new value goes
 * through {@link #set}, so what changes is seen, drawn and, inside a navigation, journaled.
 * </p>
 * <p>
 * Only the framework extends it ({@link ErrorProp}): its constructor is not public.
 * </p>
 */
public class Prop<T> {

    private final Scope owner;

    /** A failed navigation leaves it as it set it ({@link Scope#keptProp}). */
    private final boolean kept;

    private volatile T value;

    /** When the value last changed, on the clock of {@link Scope#stamp()}: 0 while it holds its initial value. */
    private volatile long changedAt;

    Prop(Scope owner, T initial, boolean kept) {
        this.owner = owner;
        this.kept = kept;
        this.value = frozen(initial);
        owner.adopt(this.value);
    }

    /** Whether a failed navigation leaves it as it set it. */
    boolean isKept() {
        return kept;
    }

    /** The current value. */
    public T get() {
        return value;
    }

    /**
     * When the value last changed through {@link #set} (or a failed navigation gave it back), on the clock of
     * {@link Scope#stamp()}: 0 while it holds its initial value. A value written with {@link #setSilently} does not
     * count — what wrote it already has it. A change is stamped once its value is in place: a stamp taken with
     * {@link Scope#stamp()} before reading the value is behind every change the value read may lack.
     */
    public long changedAt() {
        return changedAt;
    }

    /** Replaces the value; tells the scope only when it changed. */
    public void set(T newValue) {
        if (Objects.equals(value, newValue)) {
            return;
        }
        var frozen = frozen(newValue);
        var journal = owner.journal();
        if (journal != null && !kept) {
            journal.record(this, value, frozen);
        }
        value = frozen;
        changedAt = Scope.nextStamp();
        owner.adopt(frozen);
        owner.changed();
    }

    /**
     * Asks for this prop to be drawn again with the value it holds: the same value must be shown again (a message that
     * repeats), or something inside it changed that {@link #set} could not see. Only this prop is drawn again: a remote
     * client gets this field alone, where {@link Scope#update()} sends the whole scope. Nothing is journaled, since the
     * value does not change.
     */
    public void touch() {
        changedAt = Scope.nextStamp();
        owner.changed();
    }

    /**
     * Gives the prop back a value it had, when a navigation that changed it failed. Like {@link #set}, the scope is told
     * only when the value restored differs from the current one: otherwise what draws it is already right.
     */
    @SuppressWarnings("unchecked")
    void restore(Object previous) {
        if (Objects.equals(value, previous)) {
            return;
        }
        value = (T) previous;
        changedAt = Scope.nextStamp();
        owner.adopt(previous);
        owner.changed();
    }

    /**
     * Replaces the value without telling the scope, and outside any navigation's journal: for what the view writes back
     * as it goes — what the user types, mirrored with no redraw at each key — and for a view that, while drawing,
     * consumes a one-shot message (an error shown once), where a redraw would take the message away. A navigation that
     * fails meanwhile leaves the value written here.
     */
    public void setSilently(T newValue) {
        value = frozen(newValue);
    }

    /** {@code value} as a prop keeps it: a collection is copied, unmodifiable. */
    @SuppressWarnings("unchecked")
    private static <T> T frozen(T value) {
        if (value instanceof List<?> list) {
            return (T) Collections.unmodifiableList(new ArrayList<>(list));
        }
        if (value instanceof Set<?> set) {
            return (T) Collections.unmodifiableSet(new LinkedHashSet<>(set));
        }
        if (value instanceof Map<?, ?> map) {
            return (T) Collections.unmodifiableMap(new LinkedHashMap<>(map));
        }
        return value;
    }

    @Override
    public String toString() {
        return String.valueOf(value);
    }
}
