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
 * A list of scopes goes in a {@link ScopesProp} ({@link Scope#scopes()}): this one refuses it, when it is made and each
 * time it is set, since its rows would neither belong to the application nor go as views.
 * </p>
 * <p>
 * Only the framework extends it ({@link ErrorProp}, {@link ScopesProp}, {@link FieldProp}): its constructor is not
 * public.
 * </p>
 */
public class Prop<T> {

    private final Scope owner;

    /** A failed navigation leaves it as it set it ({@link Scope#keptProp}). */
    private final boolean kept;

    /** Set only by the framework ({@link Dialogs}): {@link #set} and {@link #setSilently} refuse. */
    private final boolean sealed;

    /** Declared to hold a list of scopes ({@link ScopesProp}): only then are a collection's scopes adopted. */
    private final boolean scopes;

    /** It held a scope, alone or in a collection: what draws it follows it, so it is never written silently. */
    private volatile boolean heldScope;

    private volatile T value;

    /** When the value last changed, on the clock of {@link Scope#stamp()}: 0 while it holds its initial value. */
    private volatile long changedAt;

    Prop(Scope owner, T initial, boolean kept) {
        this(owner, initial, kept, false);
    }

    Prop(Scope owner, T initial, boolean kept, boolean sealed) {
        this(owner, initial, kept, sealed, false);
    }

    Prop(Scope owner, T initial, boolean kept, boolean sealed, boolean scopes) {
        this.owner = owner;
        this.kept = kept;
        this.sealed = sealed;
        this.scopes = scopes;
        this.value = frozen(checked(initial));
        this.heldScope = holdsScope(this.value);
        owner.register(this);
    }

    /** The scope it belongs to. */
    final Scope owner() {
        return owner;
    }

    /** Whether it is declared to hold a list of scopes ({@link Scope#scopes()}). */
    public boolean holdsScopes() {
        return scopes;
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
     * When the value last changed through {@link #set} (or a failed navigation gave it back, or {@link #touch} asked for
     * it to be drawn again), on the clock of {@link Scope#stamp()}: 0 while it holds its initial value. A value written
     * with {@link #setSilently} does not count — what wrote it already has it. While a change is being made it is
     * {@link Long#MAX_VALUE}, later than any stamp: a writing that reads the prop meanwhile takes it, whatever value it
     * finds. The change is stamped once its value is in place, so the stamp is later than one taken before reading the
     * value ({@link Scope#stamp()}), and a value read before it was in place goes again the next time.
     */
    public long changedAt() {
        return changedAt;
    }

    /**
     * Replaces the value; tells the scope only when it changed.
     *
     * @throws IllegalArgumentException on a prop only the framework sets (a dialog's)
     */
    public void set(T newValue) {
        if (sealed) {
            throw new IllegalArgumentException("Only the framework sets this prop: ask through the application's dialogs");
        }
        put(newValue);
    }

    /** {@link #set}, for the framework's own props too. */
    void put(T newValue) {
        if (Objects.equals(value, newValue)) {
            return;
        }
        var frozen = frozen(checked(newValue));
        var journal = owner.journal();
        if (journal != null && !kept) {
            journal.record(this, value, frozen);
        }
        changedAt = Scope.STAMPING;
        value = frozen;
        heldScope |= holdsScope(frozen);
        owner.adopt(frozen, scopes);
        changedAt = Scope.nextStamp();
        owner.tellUpdater();
    }

    /**
     * Asks for this prop to be drawn again with the value it holds: the same value must be shown again (a message that
     * repeats), or something inside it changed that {@link #set} could not see. Only this prop is drawn again: a remote
     * client gets this field alone, where {@link Scope#changed()} sends the whole scope. Nothing is journaled, since the
     * value does not change.
     */
    public void touch() {
        changedAt = Scope.STAMPING;
        changedAt = Scope.nextStamp();
        owner.tellUpdater();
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
        changedAt = Scope.STAMPING;
        value = (T) previous;
        owner.adopt(previous, scopes);
        changedAt = Scope.nextStamp();
        owner.tellUpdater();
    }

    /**
     * Replaces the value without telling the scope, and outside any navigation's journal: for what the view writes back
     * as it goes — what the user types, mirrored with no redraw at each key — and for a view that, while drawing,
     * consumes a one-shot message (an error shown once), where a redraw would take the message away. A navigation that
     * fails meanwhile leaves the value written here.
     *
     * @throws IllegalArgumentException on a prop that holds scopes (what draws them follows the prop, so a change is set),
     *             and on one only the framework sets
     */
    public void setSilently(T newValue) {
        if (sealed) {
            throw new IllegalArgumentException("Only the framework sets this prop: ask through the application's dialogs");
        }
        // a prop that ever held a scope goes to a patch as a view's id: a silent value would leave the views behind it
        if (scopes || heldScope || holdsScope(newValue)) {
            throw new IllegalArgumentException(owner.nameOf(this) + " holds scopes: change it with set, which the views follow");
        }
        value = frozen(newValue);
    }

    /** {@code value}, refused when it is a list of scopes and this prop is not declared to hold one. */
    private <V> V checked(V value) {
        if (!scopes && value instanceof Iterable<?> items) {
            for (var item : items) {
                if (item instanceof Scope) {
                    throw new IllegalArgumentException(owner.nameOf(this)
                            + " holds scopes in a list: declare it with scopes()");
                }
            }
        }
        return value;
    }

    /** Whether {@code value} is a scope, or a collection with one. */
    private static boolean holdsScope(Object value) {
        if (value instanceof Scope) {
            return true;
        }
        if (value instanceof Iterable<?> items) {
            for (var item : items) {
                if (item instanceof Scope) {
                    return true;
                }
            }
        }
        return false;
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
