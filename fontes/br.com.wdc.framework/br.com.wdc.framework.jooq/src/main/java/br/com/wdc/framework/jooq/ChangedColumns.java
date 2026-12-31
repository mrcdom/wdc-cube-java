package br.com.wdc.framework.jooq;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;

import br.com.wdc.framework.domain.repository.Repository;

/**
 * The columns an update sets: each one only when its field changed, by {@link Repository#changed}'s rule (the
 * projection marks the field, and its value differs from the old bean's by content), and the UPDATE they make, which
 * goes out only when one was set.
 *
 * <p>
 * A repository's update is the list of its columns, with no {@code if} per column and no flag of its own:
 *
 * <pre>{@code
 * var columns = ChangedColumns.of(dsl(), EN_PRODUCT, newBean, oldBean, projection);
 * columns.set(Product::name, EN_PRODUCT.NAME);
 * columns.set(Product::price, EN_PRODUCT.PRICE, BaseRepositoryImpl::decimal);
 * var imageChanged = columns.set(Product::image, EN_PRODUCT.IMAGE, ProductRepositoryImpl::imageOrNull);
 * var updated = columns.execute(EN_PRODUCT.ID.eq(newBean.id()));
 * }</pre>
 *
 * <p>
 * A getter may be any function of the entity, a value derived from it too (the id of a related entity): it is applied
 * to the projection, the new bean and the old one alike. A conversion runs only for a column that is set, so a check
 * of the value it makes is a check of what is written. Each {@code set} answers whether it set its column, for what
 * the update does after it (a cache, the rows the entity owns); {@link #changed} asks the same of a field no column
 * holds. A moment or a time of day is written as its column keeps it, cut at the digits the column declares
 * ({@link DataGuardListener#cut(Object, Field)}).
 *
 * @param <E> the entity
 */
public final class ChangedColumns<E> {

    private final DSLContext dsl;
    private final Table<?> table;
    private final E newBean;
    private final E oldBean;
    private final E projection;
    private final Map<Field<?>, Object> values = new LinkedHashMap<>();

    private ChangedColumns(DSLContext dsl, Table<?> table, E newBean, E oldBean, E projection) {
        this.dsl = Objects.requireNonNull(dsl, "dsl");
        this.table = Objects.requireNonNull(table, "table");
        this.newBean = Objects.requireNonNull(newBean, "newBean");
        this.oldBean = oldBean;
        this.projection = Objects.requireNonNull(projection, "projection");
    }

    /**
     * The columns of an update of {@code table}, from the new state, the old one ({@code null}: every field the
     * projection marks has changed) and the projection that says which fields the update carries.
     */
    public static <E> ChangedColumns<E> of(DSLContext dsl, Table<?> table, E newBean, E oldBean, E projection) {
        return new ChangedColumns<>(dsl, table, newBean, oldBean, projection);
    }

    /** Whether the field changed, by {@link Repository#changed}'s rule: the projection marks it, and its value differs. */
    public boolean changed(Function<E, ?> getter) {
        return Repository.changed(this.newBean, this.oldBean, this.projection, getter);
    }

    /** Sets {@code column} to the field's new value when the field changed; answers whether it did. */
    public <V> boolean set(Function<E, V> getter, Field<V> column) {
        return set(getter, column, Function.identity());
    }

    /**
     * Sets {@code column} to the field's new value made by {@code convert} when the field changed; answers whether it
     * did. {@code convert} runs only then, and gets a {@code null} too: it may give the column's own value for none
     * ({@code v -> Boolean.TRUE.equals(v)} for a required flag).
     */
    public <V, C> boolean set(Function<E, V> getter, Field<C> column, Function<? super V, ? extends C> convert) {
        if (!changed(getter)) {
            return false;
        }
        keep(column, convert.apply(getter.apply(this.newBean)));
        return true;
    }

    /**
     * Sets {@code column} to the field's new value when the field changed and {@code accepts} takes the value (a
     * required column, never written empty); answers whether it did.
     */
    public <V> boolean setIf(Function<E, V> getter, Predicate<? super V> accepts, Field<V> column) {
        return setIf(getter, accepts, column, Function.identity());
    }

    /**
     * Sets {@code column} to the field's new value made by {@code convert} when the field changed and {@code accepts}
     * takes the value; answers whether it did. {@code convert} runs only then.
     */
    public <V, C> boolean setIf(Function<E, V> getter, Predicate<? super V> accepts, Field<C> column,
            Function<? super V, ? extends C> convert) {
        if (!changed(getter)) {
            return false;
        }
        var value = getter.apply(this.newBean);
        if (!accepts.test(value)) {
            return false;
        }
        keep(column, convert.apply(value));
        return true;
    }

    /**
     * Sets the columns {@code columns} makes from the field's new value (a value written in more than one column)
     * when the field changed; answers whether it did. A column's value is a value; an expression goes by
     * {@link #putExpression}.
     *
     * @throws IllegalArgumentException when {@code columns} gives a column an expression
     */
    public <V> boolean setAll(Function<E, V> getter,
            Function<? super V, ? extends Map<? extends Field<?>, ?>> columns) {
        if (!changed(getter)) {
            return false;
        }
        columns.apply(getter.apply(this.newBean))
                .forEach((column, value) -> keep(column, Zoneless.noExpression(column, value)));
        return true;
    }

    /** Sets {@code column} to {@code value}, for a rule of its own (one that reads more than one field). */
    public <C> void put(Field<C> column, C value) {
        keep(column, value);
    }

    /**
     * Keeps {@code value} for {@code column} as the column keeps it: a moment cut at the digits the column declares, a
     * day or a wall-clock time bound with no zone ({@link Zoneless}) whatever made the column.
     */
    private void keep(Field<?> column, Object value) {
        this.values.put(column, Zoneless.value(column,
                DataGuardListener.cut(value, DataGuardListener.digitsOf(column.getDataType()))));
    }

    /**
     * Sets {@code column} to the expression {@code value} ({@code GOAL.plus(5)}), for a rule of its own; a name of its
     * own, so {@code put(column, null)} is a value.
     */
    public <C> void putExpression(Field<C> column, Field<C> value) {
        this.values.put(column, value);
    }

    /** Whether no column is set: the update would change nothing. */
    public boolean isEmpty() {
        return this.values.isEmpty();
    }

    /**
     * Runs the UPDATE of the columns set over the rows {@code where} picks, and answers whether it changed one; with no
     * column set it runs nothing and answers {@code false}.
     */
    public boolean execute(Condition where) {
        if (this.values.isEmpty()) {
            return false;
        }
        return this.dsl.update(this.table)
                .set(this.values)
                .where(where)
                .execute() > 0;
    }
}
