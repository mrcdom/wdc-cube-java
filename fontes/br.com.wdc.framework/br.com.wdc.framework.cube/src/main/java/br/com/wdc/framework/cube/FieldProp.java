package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import br.com.wdc.framework.commons.function.ThrowingConsumer;

/**
 * A field of a form: a {@link Prop} the view writes as the user types. The scope declares it once, with the form data
 * name and the decoding of its value ({@link FormParam}), and says when what the user types reaches the host:
 *
 * <pre>
 * public final FieldProp&lt;String&gt; street = field(FormParam.asString("street"), "");      // with the next event
 * public final FieldProp&lt;String&gt; cep = liveField(5, FormParam.asString("cep"), "");     // at once
 * </pre>
 *
 * A {@link Scope#field field} goes with the page's next event, of any of its views: the value travels in that event's
 * form data, and the host applies it before running the event, with no message of its own. A
 * {@link Scope#liveField live field} goes at once: on the wire it is an event its view fires without the user, with
 * that code and the value, so the page does not show itself busy.
 * <p>
 * The presenter binds a reaction only where it has one, once, with a method reference named like the field:
 * {@code scope.cep.onInput(this::onCep)}. It runs as an action of the presenter the scope belongs to (guarded, its
 * failure to {@link AbstractPresenter#onActionFailure}), and only when the value changed. A field without one only
 * holds what the user typed, for the presenter to read when it needs it (a save).
 * </p>
 * <p>
 * What the user typed is held without being drawn again: the view already shows it. What the presenter writes
 * afterwards ({@link #set}, a value normalized as it was typed) goes out as any prop's change, and a value equal to what
 * the user typed does not go out. A local view (one that runs beside its presenter) writes with {@link #input}; a remote
 * view through the writer its generated emitter has for the field ({@code send.street(value)}).
 * </p>
 * <p>
 * A ciphered value ({@link FormParam#ciphered}, a password) is no field: the field's value is part of its scope, which
 * goes to the client whole the first time and after a reconnection. A secret goes as the value of the event that uses
 * it.
 * </p>
 * <p>
 * A field that shows what is wrong with it is a {@link MarkedField}, whose checks a {@link FormChecks} runs.
 * </p>
 *
 * @param <T> the type of the value
 */
public class FieldProp<T> extends Prop<T> {

    private final FormParam<T> param;

    /** The event a live field goes as; {@code null} for one that goes with the next event. */
    private final FieldEvent<T> event;

    /** What the presenter does when the value changes; {@code null} while none is bound. */
    private volatile ThrowingConsumer<T> reaction;

    /** What runs after the reaction, failed or not, once the value changed ({@link FormChecks}). */
    private final List<Runnable> afterInput = new CopyOnWriteArrayList<>();

    FieldProp(Scope owner, int code, FormParam<T> param, T initial, boolean live) {
        super(owner, Objects.requireNonNull(param, "param").name(), initial, false);
        this.param = param;
        if (param.ciphered()) {
            // what the field holds goes back with its scope, whole, the next time the scope goes whole
            throw new IllegalArgumentException(param.name() + " is ciphered: a secret goes as an event's value, which the "
                    + "scope does not keep, never as a field");
        }
        if (param.kind() != FormParam.Kind.VALUE) {
            throw new IllegalArgumentException(param.name() + " carries " + (param.kind() == FormParam.Kind.FILES
                    ? "files" : "a list's order") + ": a field holds a text, a number, a boolean, an enum, a day, a "
                            + "moment or a time; the rest goes as an event's value");
        }
        this.event = live ? owner.declareField(new FieldEvent<>(owner, code, this)) : null;
    }

    /** The form data name and the decoding of the value. */
    public FormParam<T> param() {
        return param;
    }

    /** Whether it goes at once ({@link Scope#liveField}), as an event of its own. */
    public boolean isLive() {
        return event != null;
    }

    /** The code of the event a live field goes as; {@code 0} for one that goes with the next event. */
    public int code() {
        return event != null ? event.code() : 0;
    }

    /**
     * What the presenter does when the user changes the value, once: {@code scope.cep.onInput(this::onCep)}. The
     * presenter that bound it lets it go when it is released, so a scope that outlives it is bound by the next one.
     *
     * @throws IllegalStateException if one is bound already
     */
    public synchronized void onInput(ThrowingConsumer<T> reaction) {
        if (this.reaction != null) {
            throw new IllegalStateException(owner().nameOf(this) + ": a reaction is bound already");
        }
        this.reaction = Objects.requireNonNull(reaction, "reaction");
    }

    /**
     * What the user typed, as the view writes it: in a turn of the actions, as an action of the presenter the scope
     * belongs to, the value is held without a redraw and, when it changed, the reaction runs, then the form's checks
     * ({@link FormChecks}): also when the reaction fails, since the value typed stays.
     */
    public void input(T value) {
        ScopeEvent.guarded(owner(), owner().nameOf(this), () -> {
            if (Objects.equals(get(), value)) {
                return;
            }
            setSilently(value);
            Exception failed = null;
            var current = this.reaction;
            if (current != null) {
                try {
                    current.acceptThrows(value);
                } catch (Exception caught) {
                    failed = caught;
                }
            }
            try {
                for (var next : this.afterInput) {
                    next.run();
                }
            } catch (RuntimeException caught) {
                if (failed == null) {
                    throw caught;
                }
                failed.addSuppressed(caught);
            }
            if (failed != null) {
                throw failed;
            }
        });
    }

    /**
     * The input of the value the form data holds for this field, decoded, when it holds one ({@link Scope#sync});
     * {@code null} when it holds none.
     */
    Runnable decoded(Map<String, Object> formData) {
        if (event != null || !formData.containsKey(param.name())) {
            return null;
        }
        var value = param.read(formData, owner().application());
        return () -> input(value);
    }

    /**
     * {@code next} runs after the reaction, in the same action, each time an input changes the value.
     *
     * @return what takes it away
     */
    final Runnable afterInput(Runnable next) {
        Objects.requireNonNull(next, "next");
        this.afterInput.add(next);
        return () -> this.afterInput.remove(next);
    }

    /** The presenter that bound the reaction was released. */

    synchronized void unbind() {
        this.reaction = null;
        this.afterInput.clear();
    }

    /** The event a live field goes as: bound to the field for good, and named in the contract by the field. */
    static final class FieldEvent<T> extends ScopeEvent {

        FieldEvent(Scope owner, int code, FieldProp<T> field) {
            super(owner, code, java.util.List.of(field.param), true);
            bindBody(field);
        }

        @SuppressWarnings("unchecked")
        @Override
        void fire(Object body, Map<String, Object> formData) {
            ((FieldProp<T>) body).input((T) read(0, formData));
        }
    }
}
