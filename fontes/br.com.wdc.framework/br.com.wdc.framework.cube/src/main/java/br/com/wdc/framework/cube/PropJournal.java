package br.com.wdc.framework.cube;

import br.com.wdc.framework.commons.util.Rethrow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the props held before a navigation changed them, so that a navigation that fails puts the composition back as
 * it was, without walking the places again.
 *
 * <p>
 * The composition lives in props: a child hands its scope to its parent's slot, which puts it in one of the parent's
 * props, and what the views show is in props too. The journal belongs to the navigation, and is handed to the redirect
 * that interrupts it. While the application has a navigation running, each prop of a scope of that application
 * ({@link Scope#journal}) keeps in its journal the value it had first, unless it is a kept prop
 * ({@link Scope#keptProp}). Undoing gives each one that value back, and asks for its redraw when that differs from the
 * current one.
 * </p>
 *
 * <p>
 * The children made while the navigation runs ({@link ChildPresenter}) are kept too: undoing releases them, so the
 * owners' children are those from before the navigation.
 * </p>
 */
final class PropJournal {

    /** By identity: a prop does not override {@code equals}. */
    private final Map<Prop<?>, Object> before = new HashMap<>();
    /** The last value the navigation set in each prop. */
    private final Map<Prop<?>, Object> written = new HashMap<>();
    private final List<Prop<?>> order = new ArrayList<>();
    /** The children made meanwhile ({@link ChildPresenter}), in the order they were made. */
    private final List<ChildPresenter<?, ?, ?>> childrenMade = new ArrayList<>();

    /** {@code child} was made while the navigation runs: undoing releases it. */
    void childMade(ChildPresenter<?, ?, ?> child) {
        this.childrenMade.add(child);
    }

    /** Called by a prop about to change from {@code value} to {@code newValue}: the first value it had is kept. */
    void record(Prop<?> prop, Object value, Object newValue) {
        if (!this.before.containsKey(prop)) {
            this.before.put(prop, value);
            this.order.add(prop);
        }
        this.written.put(prop, newValue);
    }

    /** Forgets what was kept: the navigation went through. */
    void discard() {
        this.before.clear();
        this.written.clear();
        this.order.clear();
        this.childrenMade.clear();
    }

    /**
     * Releases the children made meanwhile, last made first, then gives every prop changed meanwhile its first value
     * back, last changed first: what a child's release changes is undone too. A prop that no longer holds what the
     * navigation set in it was written since by someone else (the view, with {@link Prop#setSilently}: what the user
     * typed meanwhile) and keeps that value. Each prop is given back whatever failed before it (what draws one, told of
     * the change); the first failure is thrown once all were, the others suppressed in it.
     */
    void undo() {
        Throwable failure = null;
        try {
            for (int i = this.childrenMade.size() - 1; i >= 0; i--) {
                try {
                    this.childrenMade.get(i)
                            .leave();
                } catch (Throwable releaseFailed) {
                    failure = CubeNavigation.joined(failure, releaseFailed);
                }
            }
            for (int i = this.order.size() - 1; i >= 0; i--) {
                var prop = this.order.get(i);
                try {
                    if (Objects.equals(prop.get(), this.written.get(prop))) {
                        prop.restore(this.before.get(prop));
                    }
                } catch (Throwable restoreFailed) {
                    failure = CubeNavigation.joined(failure, restoreFailed);
                }
            }
        } finally {
            discard();
        }
        if (failure != null) {
            throw Rethrow.asRuntimeException(failure);
        }
    }
}
