package br.com.wdc.framework.cube;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The checks of a form, run as one: each {@link MarkedField}'s checks, the form's {@code submitted} and
 * {@code changed}. The presenter makes it once, over its own scope ({@link AbstractPresenter#formChecks}), and
 * declares each field's checks in order:
 *
 * <pre>
 * private final FormChecks&lt;Message&gt; form = this.&lt;Message&gt;formChecks()
 *         .onSubmit(this.scope.name, Checks::required)
 *         .atOnce(this.scope.cpf, Cpf::check)
 *         .tracks(this.scope.marketing)
 *         .changedIn(this.scope.dirty);
 *
 * private void onSave() {
 *     if (!this.form.submit()) {
 *         return;                 // every field marked
 *     }
 *     ...
 * }
 * </pre>
 *
 * A check answers what is wrong with a value, {@code null} for nothing. One {@link #atOnce at once} marks the field as
 * soon as the value is wrong (a CPF whose check digit fails); one {@link #onSubmit on submit} only once the form was
 * {@link #submit submitted} (a required field left empty). A field's mark is the first of its checks, in the order
 * declared, that finds something wrong.
 * <p>
 * Each input that changes a checked or {@link #tracks tracked} field, after its reaction (also one that
 * fails: the value typed stays), makes the form {@link #isChanged changed} and marks the fields again. What the presenter sets itself (a record loaded) is marked
 * when it says so: {@link #check}, or {@link #reset} for a new draft, neither submitted nor changed.
 * </p>
 * <p>
 * The form's states are the presenter's own ({@link AbstractPresenter#state}), which a failed navigation takes back with
 * the rest.
 * </p>
 *
 * @param <M> the type of a mark: the application's message
 */
public final class FormChecks<M> {

    private record Check<T, M>(MarkedField<T, M> field, Function<? super T, ? extends M> rule, boolean atOnce) {

        M run(boolean strict) {
            return atOnce || strict ? rule.apply(field.get()) : null;
        }
    }

    private final Scope scope;

    /** Keeps what to take away when the presenter that made it is released. */
    private final Consumer<Runnable> onRelease;

    /** The checks of each field, by field, in the order the fields were first named. */
    private final Map<MarkedField<?, M>, List<Check<?, M>>> checks = new LinkedHashMap<>();

    /** The fields whose input this form follows. */
    private final Map<FieldProp<?>, Boolean> followed = new IdentityHashMap<>();

    private final Prop<Boolean> submitted;

    private Prop<Boolean> changed;

    FormChecks(Scope scope, Consumer<Runnable> onRelease) {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.onRelease = Objects.requireNonNull(onRelease, "onRelease");
        // the presenter's own state: a failed navigation takes it back, and no client gets it
        this.submitted = Prop.state(scope, "submitted", false);
        this.changed = Prop.state(scope, "changed", false);
    }

    /** {@code rule} marks {@code field} as soon as it finds something wrong with its value. */
    public <T> FormChecks<M> atOnce(MarkedField<T, M> field, Function<? super T, ? extends M> rule) {
        return add(new Check<>(field, rule, true));
    }

    /** {@code rule} marks {@code field} once the form was submitted. */
    public <T> FormChecks<M> onSubmit(MarkedField<T, M> field, Function<? super T, ? extends M> rule) {
        return add(new Check<>(field, rule, false));
    }

    /** An input to these fields, which have no checks, makes the form changed too. */
    public FormChecks<M> tracks(FieldProp<?>... fields) {
        for (var field : fields) {
            follow(field);
        }
        return this;
    }

    /** The form's {@code changed} is kept in {@code prop}, a prop of the scope its view reads (a Save to enable). */
    public FormChecks<M> changedIn(Prop<Boolean> prop) {
        this.requireOwn(Objects.requireNonNull(prop, "prop"));
        prop.set(Boolean.TRUE.equals(this.changed.get()));
        this.changed = prop;
        return this;
    }

    /** The user tries to save: every field is marked; answers whether nothing is wrong. */
    public boolean submit() {
        this.submitted.set(true);
        check();
        return valid();
    }

    /** Whether nothing is wrong, every check run as after a submit; marks nothing. */
    public boolean valid() {
        for (var field : this.checks.values()) {
            if (markOf(field, true) != null) {
                return false;
            }
        }
        return true;
    }

    /** Marks the fields again, from what they hold now: after the presenter set them. */
    public void check() {
        boolean strict = isSubmitted();
        for (var entry : this.checks.entrySet()) {
            entry.getKey().error.set(markOf(entry.getValue(), strict));
        }
    }

    /** Something of the form outside its fields changed (a part another presenter holds): changed, marked again. */
    public void markChanged() {
        this.changed.set(true);
        check();
    }

    /** A new draft: neither submitted nor changed, and the fields marked again. */
    public void reset() {
        this.submitted.set(false);
        this.changed.set(false);
        check();
    }

    /** Whether the user tried to save since the last {@link #reset}. */
    public boolean isSubmitted() {
        return Boolean.TRUE.equals(this.submitted.get());
    }

    /** Whether an input changed the form since the last {@link #reset}. */
    public boolean isChanged() {
        return Boolean.TRUE.equals(this.changed.get());
    }

    private <T> FormChecks<M> add(Check<T, M> check) {
        Objects.requireNonNull(check.rule(), "rule");
        this.requireOwn(check.field());
        this.checks.computeIfAbsent(check.field(), f -> new ArrayList<>())
                .add(check);
        follow(check.field());
        return this;
    }

    private void follow(FieldProp<?> field) {
        this.requireOwn(Objects.requireNonNull(field, "field"));
        if (this.followed.put(field, Boolean.TRUE) == null) {
            this.onRelease.accept(field.afterInput(this::markChanged));
        }
    }

    /** A prop of another scope would mark, or follow, a form this presenter does not show. */
    private void requireOwn(Prop<?> prop) {
        if (prop.owner() != this.scope) {
            throw new IllegalArgumentException(prop.owner()
                    .nameOf(prop) + " is not a prop of " + this.scope.getClass()
                            .getSimpleName());
        }
    }

    private M markOf(List<Check<?, M>> field, boolean strict) {
        for (var check : field) {
            var mark = check.run(strict);
            if (mark != null) {
                return mark;
            }
        }
        return null;
    }
}
