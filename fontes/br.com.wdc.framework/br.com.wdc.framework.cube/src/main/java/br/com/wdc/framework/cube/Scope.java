package br.com.wdc.framework.cube;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The state of a piece of screen: what is drawn. Observed fields are {@link Prop}s made with {@link #prop}; actions are
 * plain fields ({@link Action}, {@link ActionOf}, {@link ActionOf2}, {@link ActionOf3}) the presenter binds.
 * <p>
 * The rendering technology installs who is told of a change ({@link #setUpdater}) when it starts drawing the scope, and
 * takes it back ({@link #clearUpdater}) when it stops: setting a prop to a different value asks for a redraw, so the
 * presenter does not call {@code changed()} after it. A scope with no updater (one a remote shell fills from JSON) just
 * keeps the values.
 * <p>
 * Changing something INSIDE a value already set (an item of the list) does not go through the prop: set a new value,
 * or call the scope's {@link #changed()}.
 * <p>
 * A scope can hold smaller scopes (declared as its inner classes): segments of the screen with their own props and
 * actions, but no presenter of their own. The presenter binds their actions and sets them into a prop of the owner;
 * the rendering technology draws each one as it draws any scope. A change in a segment redraws only what draws the
 * segment: until the owner's drawing asks for it, nothing does, and the owner's drawing then draws it as it is. When a scope leaves the props that held it, it is the
 * rendering technology that lets go of what drew it: the presenter does not take part. For a remote client the segment
 * has its own {@link #dispatch(int, Map) dispatch}, running the event it declares with that code
 * ({@link #event}, {@link #eventOf}).
 */
public abstract class Scope {

    /** The clock of changes: each change of a prop, and each {@link #changed()}, takes the next tick. */
    private static final AtomicLong CLOCK = new AtomicLong();

    /**
     * A stamp while a change is being made ({@link Prop#changedAt()}, {@link #updatedAt()}): later than any tick, so that a
     * writing that reads the scope meanwhile takes the change.
     */
    static final long STAMPING = Long.MAX_VALUE;

    private volatile Runnable updater;

    /** When {@link #changed()} last asked for the whole scope to be drawn again, on the clock of {@link #stamp()}. */
    private volatile long updatedAt;

    /**
     * The application this scope belongs to: set when the presenter is made with it ({@link AbstractPresenter}), and
     * passed on to every scope held in a prop of this one, alone or in a collection, as it comes in.
     */
    private volatile CubeApplication app;

    /**
     * The presenter whose actions this scope's events are: the one made with it, or, for a segment or a row, the one of
     * the scope that first held it. A failure of an event goes to it ({@link AbstractPresenter#onActionFailure}).
     */
    private volatile AbstractPresenter<?, ?> presenter;

    /** The props of this scope, as they were made. */
    private final List<Prop<?>> props = new ArrayList<>();

    /** The actions a remote client fires on this scope, by event code, in the order the scope declares them. */
    private final Map<Integer, ScopeEvent> events = new LinkedHashMap<>();

    /** The form's fields ({@link FieldProp}), in the order the scope declares them. */
    private final List<FieldProp<?>> fields = new ArrayList<>();

    /** {@link #formNames}, made on the first sync, once every field and event is declared. */
    private Set<String> formNames;

    /**
     * The name of {@code prop}'s field in this scope's class, for a message: {@code "CartScope.rows"}. Where the field
     * cannot be found (while it is being made, or with no reflection), the class's name and {@code "a prop"}.
     */
    final String nameOf(Prop<?> prop) {
        var type = getClass();
        try {
            for (Class<?> c = type; c != null && c != Scope.class; c = c.getSuperclass()) {
                for (var field : c.getDeclaredFields()) {
                    if (Prop.class.isAssignableFrom(field.getType())) {
                        field.setAccessible(true);
                        var value = field.get(this);
                        if (value == prop) {
                            return type.getSimpleName() + "." + field.getName();
                        }
                        if (value instanceof MarkedField<?, ?> marked && marked.error == prop) {
                            return type.getSimpleName() + "." + field.getName() + "Error";
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            // no reflection here: the class's name alone
        }
        return "A prop of " + type.getSimpleName();
    }

    /** A prop with no value. */
    protected final <T> Prop<T> prop() {
        return new Prop<>(this, null, false);
    }

    /** A prop with an initial value. */
    protected final <T> Prop<T> prop(T initial) {
        return new Prop<>(this, initial, false);
    }

    /**
     * An observed list of scopes, the rows of a list ({@link ScopesProp}): its rows belong to this scope's application,
     * and a remote client gets it as {@code "<name>ViewIds"}. No rows to begin with.
     */
    protected final <S extends Scope> ScopesProp<S> scopes() {
        return new ScopesProp<>(this);
    }

    /** A prop only the framework sets ({@link Dialogs}): {@link Prop#set} refuses it. */
    final <T> Prop<T> sealedProp() {
        return new Prop<>(this, null, false, true);
    }

    /** A file the view saves at once ({@link DownloadProp}): none to begin with. */
    protected final DownloadProp downloadProp() {
        return new DownloadProp(this);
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

    /**
     * A field of the form that goes with the page's next event ({@link FieldProp}):
     * {@code public final FieldProp<String> street = field(FormParam.asString("street"), "");}. The view keeps what the
     * user types and it goes in the next event's form data, with no message of its own: for what matters only when
     * the form is used (a save).
     */
    protected final <T> FieldProp<T> field(FormParam<T> param, T initial) {
        return addField(new FieldProp<>(this, 0, param, initial, false));
    }

    /**
     * A field of the form that goes at once ({@link FieldProp}), as an event its view fires without the user, with
     * {@code code} and the value: {@code public final FieldProp<String> cep = liveField(5, FormParam.asString("cep"), "");}.
     * For what the presenter follows as it is typed (a lookup, a total, a Save to enable).
     */
    protected final <T> FieldProp<T> liveField(int code, FormParam<T> param, T initial) {
        return addField(new FieldProp<>(this, code, param, initial, true));
    }

    /**
     * A field of the form that goes with the page's next event and shows what is wrong with it ({@link MarkedField}):
     * {@code public final MarkedField<String, Message> name = markedField(FormParam.asString("name"), "");}.
     */
    protected final <T, M> MarkedField<T, M> markedField(FormParam<T> param, T initial) {
        return addField(new MarkedField<>(this, 0, param, initial, false));
    }

    /**
     * A field of the form that goes at once and shows what is wrong with it ({@link MarkedField}):
     * {@code public final MarkedField<String, Message> cpf = markedLiveField(2, FormParam.asString("cpf"), "");}.
     */
    protected final <T, M> MarkedField<T, M> markedLiveField(int code, FormParam<T> param, T initial) {
        return addField(new MarkedField<>(this, code, param, initial, true));
    }

    private <F extends FieldProp<?>> F addField(F field) {
        this.fields.add(field);
        return field;
    }

    /** The event a live field goes as, declared as any other. */
    final <E extends ScopeEvent> E declareField(E event) {
        return declare(event);
    }

    /** The form's fields, in the order the scope declares them. */
    public final List<FieldProp<?>> fields() {
        return Collections.unmodifiableList(fields);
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
     * Asks for a redraw of the whole scope, of what draws it. What changed is not
     * known, so a remote client gets every field again. A change a prop can name is drawn with {@link Prop#touch()},
     * which sends that field alone; this is for what no prop holds.
     */
    public final void changed() {
        updatedAt = STAMPING;
        updatedAt = nextStamp();
        tellUpdater();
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

    /**
     * When {@link #changed()} last asked for the whole scope to be drawn again: 0 if it never did, {@link Long#MAX_VALUE}
     * while it asks.
     */
    public final long updatedAt() {
        return updatedAt;
    }

    /**
     * An action a remote client fires, with no values: {@code public final Event onBuy = event(1);}. The presenter
     * binds it ({@code scope.onBuy.bind(this::onBuy)}).
     */
    protected final Event event(int code) {
        return declare(new Event(this, code, false));
    }

    /**
     * An action a remote client fires with a value it reads from the form data:
     * {@code public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"));}.
     */
    protected final <T> EventOf<T> eventOf(int code, FormParam<T> param) {
        return declare(new EventOf<>(this, code, param, false));
    }

    /** An action a remote client fires with two values it reads from the form data. */
    protected final <T, U> EventOf2<T, U> eventOf2(int code, FormParam<T> first, FormParam<U> second) {
        return declare(new EventOf2<>(this, code, first, second, false));
    }

    /** An action a remote client fires with three values it reads from the form data. */
    protected final <T, U, V> EventOf3<T, U, V> eventOf3(int code, FormParam<T> first, FormParam<U> second,
            FormParam<V> third) {
        return declare(new EventOf3<>(this, code, first, second, third, false));
    }

    /**
     * An action a remote view fires without the user, with no values: what it goes by is the view's own (a timer, a
     * measure). It goes as any other, but the page does not show itself busy waiting for its answer.
     */
    protected final Event silentEvent(int code) {
        return declare(new Event(this, code, true));
    }

    /**
     * An action a remote view fires without the user, with a value it measured:
     * {@code public final EventOf<Integer> onItemSizeCapacityChanged = silentEventOf(3, FormParam.asInt("p.capacity"));}.
     */
    protected final <T> EventOf<T> silentEventOf(int code, FormParam<T> param) {
        return declare(new EventOf<>(this, code, param, true));
    }

    /** An action a remote view fires without the user, with two values ({@link #silentEventOf}). */
    protected final <T, U> EventOf2<T, U> silentEventOf2(int code, FormParam<T> first, FormParam<U> second) {
        return declare(new EventOf2<>(this, code, first, second, true));
    }

    /** An action a remote view fires without the user, with three values ({@link #silentEventOf}). */
    protected final <T, U, V> EventOf3<T, U, V> silentEventOf3(int code, FormParam<T> first, FormParam<U> second,
            FormParam<V> third) {
        return declare(new EventOf3<>(this, code, first, second, third, true));
    }

    private <E extends ScopeEvent> E declare(E event) {
        if (events.putIfAbsent(event.code(), event) != null) {
            throw new IllegalStateException(getClass().getSimpleName() + ": event code " + event.code() + " is declared twice");
        }
        return event;
    }

    /** The events this scope declares, in the order it declares them. */
    public final Collection<ScopeEvent> events() {
        return Collections.unmodifiableCollection(events.values());
    }

    /** A prop made for this scope: a scope it starts with belongs to this scope's application once it has one. */
    final void register(Prop<?> prop) {
        this.props.add(prop);
        adopt(prop.get(), prop.holdsScopes());
    }

    /**
     * A scope that comes into a prop of this one belongs to the same application: a segment, alone in a prop, and the
     * rows of a list declared with {@link #scopes()} ({@code list}).
     */
    final void adopt(Object value, boolean list) {
        var application = this.app;
        if (application == null && this.presenter == null) {
            return;
        }
        if (value instanceof Scope child) {
            child.attach(application, this.presenter);
        } else if (list && value instanceof Iterable<?> items) {
            for (var item : items) {
                if (item instanceof Scope child) {
                    child.attach(application, this.presenter);
                }
            }
        }
    }

    /** This scope, and every scope held in its props, belongs to this application. */
    final void attach(CubeApplication application) {
        attach(application, null);
    }

    /**
     * This scope, and every scope held in its props, belongs to this application; its events are the actions of
     * {@code owner} unless it has a presenter already (a presenter's own scope, set into its parent's slot).
     */
    final void attach(CubeApplication application, AbstractPresenter<?, ?> owner) {
        if (this.formNames == null) {
            this.checkDeclarations();
        }
        var current = this.presenter;
        var adopted = owner != null && current != owner && (current == null || current.isReleased());
        if (this.app == application && !adopted) {
            return;
        }
        this.app = application;
        if (adopted) {
            this.presenter = owner;
        }
        for (var prop : this.props) {
            adopt(prop.get(), prop.holdsScopes());
        }
    }

    /**
     * The presenter this scope belongs to: the one made with it, or, for a segment or a row, the one of the scope that
     * first held it. {@code null} while none holds it.
     */
    public final AbstractPresenter<?, ?> presenter() {
        return this.presenter;
    }

    /**
     * The journal of the navigation running in this scope's application. {@code null} outside a navigation, and for a
     * scope that belongs to no application (a remote shell's, or one not yet set into a prop).
     *
     * @throws IllegalStateException on a thread other than the navigation's
     */
    final PropJournal journal() {
        var application = this.app;
        if (application == null) {
            return null;
        }
        var navigation = application.navigation;
        return navigation != null ? navigation.journalFor(this) : null;
    }

    /** The application this scope belongs to; {@code null} while it belongs to none. */
    final CubeApplication application() {
        return this.app;
    }

    /**
     * Runs the event of {@code eventCode} that a remote client fired, reading its values from {@code formData}. A code
     * the scope does not declare, or one no presenter bound, is the client's mistake ({@link ClientInputException}).
     */
    public final void dispatch(int eventCode, Map<String, Object> formData) {
        var event = events.get(eventCode);
        if (event == null) {
            throw new ClientInputException(getClass().getSimpleName() + ": event code " + eventCode + " is not declared");
        }
        event.dispatch(formData);
    }

    /**
     * Takes from the form data a remote view sends before its events the values of the fields that go with the next
     * event ({@link #field}): each one the form data holds is {@link FieldProp#input input}, as the user typed it. A
     * live field goes as its own event, and is not read here. Every value is checked before any is taken: a form that
     * is refused leaves every field as it was.
     *
     * @throws ClientInputException when a name is no field of the scope and no value one of its events reads, or a
     *         value does not decode
     */
    public final void sync(Map<String, Object> formData) {
        var known = formNames();
        for (var name : formData.keySet()) {
            if (!known.contains(name)) {
                throw new ClientInputException(getClass().getSimpleName() + ": the form name " + name
                        + " is no field and no value an event reads");
            }
        }
        var taken = new ArrayList<Runnable>();
        for (var field : fields) {
            var input = field.decoded(formData);
            if (input != null) {
                taken.add(input);
            }
        }
        taken.forEach(Runnable::run);
    }

    /**
     * Checks what the scope declares, once every field and event is, when it first belongs to an application: each
     * field goes in the form data under its own name, and no field has the name of a value an event reads. Where there
     * is no reflection (TeaVM, Codename One) the names of the properties are not read, and the first check is the view
     * contract's generator's.
     *
     * @throws IllegalStateException naming the field that breaks one
     */
    private void checkDeclarations() {
        var type = getClass();
        try {
            for (Class<?> c = type; c != null && c != Scope.class; c = c.getSuperclass()) {
                for (var property : c.getDeclaredFields()) {
                    if (!FieldProp.class.isAssignableFrom(property.getType())) {
                        continue;
                    }
                    property.setAccessible(true);
                    if (property.get(this) instanceof FieldProp<?> field && !field.param()
                            .name()
                            .equals(property.getName())) {
                        throw new IllegalStateException(type.getSimpleName() + "." + property.getName()
                                + " goes in the form data as " + field.param()
                                        .name()
                                + ": a field goes under its own name");
                    }
                }
            }
        } catch (ReflectiveOperationException | UnsupportedOperationException | SecurityException noReflection) {
            // no reflection here: the generator checks the names
        }
        this.formNames();
    }

    /**
     * The names the form data of this scope's view may hold: its fields', and the values its events read.
     *
     * @throws IllegalStateException when a field has the name of a value an event reads: the two would be one form
     *         value (the generator refuses it too)
     */
    private Set<String> formNames() {
        var names = this.formNames;
        if (names == null) {
            var fieldNames = new HashSet<String>();
            var fieldEvents = new HashSet<Integer>();
            for (var field : fields) {
                fieldNames.add(field.param()
                        .name());
                if (field.isLive()) {
                    fieldEvents.add(field.code());
                }
            }
            names = new HashSet<String>(fieldNames);
            for (var event : events.values()) {
                if (fieldEvents.contains(event.code())) {
                    // a live field's own event reads the field
                    continue;
                }
                for (var param : event.params()) {
                    if (fieldNames.contains(param)) {
                        throw new IllegalStateException(getClass().getSimpleName() + ": the field " + param
                                + " has the name of a value an event reads");
                    }
                    names.add(param);
                }
            }
            this.formNames = names;
        }
        return names;
    }

    /** Tells what draws this scope that it changed; while nothing draws it, no one is told. */
    final void tellUpdater() {
        var u = this.updater;
        if (u != null) {
            u.run();
        }
    }
}
