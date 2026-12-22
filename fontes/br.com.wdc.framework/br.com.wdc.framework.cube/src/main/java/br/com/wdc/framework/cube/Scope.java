package br.com.wdc.framework.cube;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The state of a piece of screen: what is drawn. Observed fields are {@link Prop}s made with {@link #prop}; actions are
 * plain fields ({@link Action}, {@link ActionOf}, {@link ActionOf2}, {@link ActionOf3}) the presenter binds.
 * <p>
 * The rendering technology installs who is told of a change ({@link #setUpdater}) when it starts drawing the scope, and
 * takes it back ({@link #clearUpdater}) when it stops: setting a prop to a different value asks for a redraw, so the
 * presenter does not call {@code update()} after it. A scope with no updater (one a remote shell fills from JSON) just
 * keeps the values.
 * <p>
 * Changing something INSIDE a value already set (an item of the list) does not go through the prop: set a new value,
 * or call the presenter's {@code update()}.
 * <p>
 * A scope can hold smaller scopes (declared as its inner classes): segments of the screen with their own props and
 * actions, but no presenter of their own. The presenter binds their actions and sets them into a prop of the owner;
 * the rendering technology draws each one as it draws any scope. Until something draws it, a change in a segment
 * redraws its owner; from then on, only what draws the segment. When a scope leaves the props that held it, it is the
 * rendering technology that lets go of what drew it: the presenter does not take part. For a remote client the segment
 * has its own {@link #skeleton(String) skeleton}, dispatching to the actions it declares with an event code
 * ({@link #event}, {@link #eventOf}).
 */
public abstract class Scope {

    /** The clock of changes: each change of a prop, and each {@link #update()}, takes the next tick. */
    private static final AtomicLong CLOCK = new AtomicLong();

    private volatile Runnable updater;

    /** When {@link #update()} last asked for the whole scope to be drawn again, on the clock of {@link #stamp()}. */
    private volatile long updatedAt;

    /** The scope that holds this one, when it adopted it: who is told of a change while nothing draws this one. */
    private volatile Scope owner;

    /** The application of the presenter made with this scope ({@link AbstractPresenter}). */
    private volatile CubeApplication app;

    /** The actions a remote client fires on this scope, by event code, in the order the scope declares them. */
    private final Map<Integer, ScopeEvent> events = new LinkedHashMap<>();

    private Consumer<Map<String, Object>> syncScope;

    /** A prop with no value. */
    protected final <T> Prop<T> prop() {
        return new Prop<>(this, null, false);
    }

    /** A prop with an initial value. */
    protected final <T> Prop<T> prop(T initial) {
        return new Prop<>(this, initial, false);
    }

    /** The error the screen shows ({@link ErrorProp}): none to begin with. */
    protected final <M> ErrorProp<M> errorProp() {
        return new ErrorProp<>(this);
    }

    /**
     * A prop a failed navigation does not take back: what it holds is not part of the composition but something said to
     * the user, such as a notice and the count of notices. A navigation that fails after emitting a notice leaves it
     * shown, next to the failure.
     */
    protected final <T> Prop<T> keptProp(T initial) {
        return new Prop<>(this, initial, true);
    }

    /** Who is told when a prop changes: what draws this scope. {@code null} tells no one. */
    public final void setUpdater(Runnable updater) {
        this.updater = updater;
    }

    /** Takes the updater back, if it is still the one given: what drew this scope no longer does. */
    public final void clearUpdater(Runnable updater) {
        if (this.updater == updater) {
            this.updater = null;
        }
    }

    /**
     * Asks for a redraw of the whole scope: of what draws it, or of its owner while nothing does. What changed is not
     * known, so a remote client gets every field again. A change a prop can name is drawn with {@link Prop#touch()},
     * which sends that field alone; this is for what no prop holds.
     */
    public final void update() {
        updatedAt = nextStamp();
        changed();
    }

    /**
     * The clock of changes as it reads now: a change made after this call has a greater stamp ({@link Prop#changedAt()},
     * {@link #updatedAt()}). Whoever draws a scope takes it before reading the values, and next time draws again only
     * what changed after it.
     */
    public static long stamp() {
        return CLOCK.get();
    }

    static long nextStamp() {
        return CLOCK.incrementAndGet();
    }

    /** When {@link #update()} last asked for the whole scope to be drawn again: 0 if it never did. */
    public final long updatedAt() {
        return updatedAt;
    }

    /** The scope that holds this one, when it adopted it. */
    public final Scope owner() {
        return owner;
    }

    /**
     * An action a remote client fires, with no values: {@code public final Event onBuy = event(1);}. The presenter
     * binds it ({@code scope.onBuy.bind(this::onBuy)}).
     */
    protected final Event event(int code) {
        return declare(new Event(this, code));
    }

    /**
     * An action a remote client fires with a value it reads from the form data:
     * {@code public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"));}.
     */
    protected final <T> EventOf<T> eventOf(int code, FormParam<T> param) {
        return declare(new EventOf<>(this, code, param));
    }

    /** An action a remote client fires with two values it reads from the form data. */
    protected final <T, U> EventOf2<T, U> eventOf2(int code, FormParam<T> first, FormParam<U> second) {
        return declare(new EventOf2<>(this, code, first, second));
    }

    /** An action a remote client fires with three values it reads from the form data. */
    protected final <T, U, V> EventOf3<T, U, V> eventOf3(int code, FormParam<T> first, FormParam<U> second,
            FormParam<V> third) {
        return declare(new EventOf3<>(this, code, first, second, third));
    }

    private <E extends ScopeEvent> E declare(E event) {
        if (events.putIfAbsent(event.code(), event) != null) {
            throw new IllegalStateException(getClass().getSimpleName() + " declares the event code " + event.code()
                    + " more than once");
        }
        return event;
    }

    /** The events this scope declares, in the order it declares them. */
    public final Collection<ScopeEvent> events() {
        return Collections.unmodifiableCollection(events.values());
    }

    /** What a remote client syncs into this scope before its events (a typed field, for instance). */
    public final void onSync(Consumer<Map<String, Object>> syncScope) {
        this.syncScope = syncScope;
    }

    /**
     * A scope set into a prop of this one (alone or in a collection) that still has no one to tell of its changes is
     * adopted: its changes redraw this scope until something draws it.
     */
    final void adopt(Object value) {
        if (value instanceof Scope child) {
            adoptScope(child);
        } else if (value instanceof Iterable<?> items) {
            for (var item : items) {
                if (item instanceof Scope child) {
                    adoptScope(child);
                }
            }
        }
    }

    private void adoptScope(Scope child) {
        if (child != this && child.updater == null && child.owner == null) {
            child.owner = this;
        }
    }

    /** The presenter made with this scope belongs to this application. */
    final void attach(CubeApplication app) {
        this.app = app;
    }

    /**
     * The journal of the navigation running in this scope's application: of the presenter that bound it or, for a
     * segment or a row, of the first scope up the owners that has one. {@code null} outside a navigation, and for a
     * scope no presenter reaches (a remote shell's, or one not yet set into a prop).
     *
     * @throws IllegalStateException on a thread other than the navigation's
     */
    final PropJournal journal() {
        for (var scope = this; scope != null; scope = scope.owner) {
            var application = scope.app;
            if (application != null) {
                var navigation = application.navigation;
                return navigation != null ? navigation.journalFor(this) : null;
            }
        }
        return null;
    }

    /** The application this scope's presenter belongs to: its own, or that of the first scope up the owners. */
    final CubeApplication application() {
        for (var scope = this; scope != null; scope = scope.owner) {
            if (scope.app != null) {
                return scope.app;
            }
        }
        return null;
    }

    /** The skeleton of this scope for a remote client: each event goes to the action declared with its code. */
    public final CubeSkeleton skeleton(String classId) {
        var name = getClass().getSimpleName();
        return new CubeSkeleton() {

            @Override
            public String classId() {
                return classId;
            }

            @Override
            public void submit(int eventCode, int eventQtde, Map<String, Object> formData) {
                var event = events.get(eventCode);
                if (event == null) {
                    throw new ClientInputException("eventCode(" + eventCode + ") not declared by " + name);
                }
                event.dispatch(formData);
            }

            @Override
            public void syncScope(Map<String, Object> formData) {
                var syncs = syncScope;
                if (syncs != null) {
                    syncs.accept(formData);
                }
            }
        };
    }

    final void changed() {
        var u = this.updater;
        if (u != null) {
            u.run();
            return;
        }
        var o = this.owner;
        if (o != null) {
            o.changed();
        }
    }
}
