package br.com.wdc.framework.jooq;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.InsertSetMoreStep;
import org.jooq.Table;

/**
 * The columns an insert writes: each field the projection marks ({@code null}: every field) and the bean gives a
 * value; a field left out leaves its column to its default ({@code DEFAULT}, or {@code NULL} when it has none). Each
 * value is written as its column keeps it, a moment cut at the digits the column declares
 * ({@link DataGuardListener#cut(Object, Field)}).
 *
 * <p>
 * A repository's insert is the list of its columns, with no {@code if} per column:
 *
 * <pre>{@code
 * var inserted = NewColumns.of(dsl(), EN_PRODUCT, product, projection)
 *         .put(EN_PRODUCT.ID, product.id())
 *         .set(Product::name, EN_PRODUCT.NAME)
 *         .set(Product::price, EN_PRODUCT.PRICE, BaseRepositoryImpl::decimal)
 *         .insert()
 *         .returning(EN_PRODUCT.PRICE)
 *         .fetchOne();
 * }</pre>
 *
 * <p>
 * A getter may be any function of the entity, a value derived from it too (the id of a related entity): it is applied
 * to the projection and to the bean alike, as in {@link ChangedColumns}. A conversion runs for each field the projection
 * marks (or every field, with no projection), and gets a {@code null} too, as in {@link ChangedColumns}: it may give a
 * required column its value for none ({@code v -> Boolean.TRUE.equals(v)}); a {@code null} it gives leaves the column
 * out, so a {@code set} with no conversion writes only a value. {@link #put} and {@link #putExpression} are the
 * repository's own (the key, a value from outside the bean): the projection does not pick them. {@link #setNull} writes
 * {@code NULL} into a column that has a default.
 *
 * @param <E> the entity
 */
public final class NewColumns<E> {

    private final DSLContext dsl;
    private final Table<?> table;
    private final E bean;
    private final E projection;
    private final Map<Field<?>, Object> values = new LinkedHashMap<>();

    private NewColumns(DSLContext dsl, Table<?> table, E bean, E projection) {
        this.dsl = Objects.requireNonNull(dsl, "dsl");
        this.table = Objects.requireNonNull(table, "table");
        this.bean = Objects.requireNonNull(bean, "bean");
        this.projection = projection;
    }

    /**
     * The columns of an insert into {@code table}, from the bean and the projection that says which fields it carries
     * ({@code null}: every field with a value).
     */
    public static <E> NewColumns<E> of(DSLContext dsl, Table<?> table, E bean, E projection) {
        return new NewColumns<>(dsl, table, bean, projection);
    }

    /** Whether the projection marks the field, or there is none: a conversion of it runs, {@code null} included. */
    public boolean marks(Function<E, ?> getter) {
        return this.projection == null || getter.apply(this.projection) != null;
    }

    /** Whether the field goes in as it is: the projection marks it (or there is none), and the bean gives a value. */
    public boolean carries(Function<E, ?> getter) {
        return marks(getter) && getter.apply(this.bean) != null;
    }

    /** Writes the field's value into {@code column} when the projection marks the field and the bean gives a value. */
    public <V> NewColumns<E> set(Function<E, V> getter, Field<V> column) {
        return set(getter, column, Function.identity());
    }

    /**
     * Writes the field's value made by {@code convert} into {@code column} when the projection marks the field (or there
     * is none); {@code convert} runs only then, and gets a {@code null} too, as in {@link ChangedColumns}; a
     * {@code null} it gives leaves the column out.
     */
    public <V, C> NewColumns<E> set(Function<E, V> getter, Field<C> column, Function<? super V, ? extends C> convert) {
        if (marks(getter)) {
            put(column, convert.apply(getter.apply(this.bean)));
        }
        return this;
    }

    /**
     * Writes the columns {@code columns} makes from the field's value (a value written in more than one column) when
     * the projection marks the field (or there is none); {@code columns} gets a {@code null} too, as in
     * {@link ChangedColumns}. A column given {@code null} is left out, and one given a {@link Field} gets the expression.
     */
    @SuppressWarnings("unchecked")
    public <V> NewColumns<E> setAll(Function<E, V> getter,
            Function<? super V, ? extends Map<? extends Field<?>, ?>> columns) {
        if (marks(getter)) {
            columns.apply(getter.apply(this.bean))
                    .forEach((column, value) -> {
                        if (value instanceof Field<?> expression) {
                            this.values.put(column, expression);
                        } else {
                            put((Field<Object>) column, value);
                        }
                    });
        }
        return this;
    }

    /**
     * Writes {@code value} into {@code column}, for a rule of its own (the key, a value from outside the bean, one that
     * reads more than one field); the projection does not pick it, and a {@code null} leaves the column out.
     */
    public <C> NewColumns<E> put(Field<C> column, C value) {
        if (value != null) {
            this.values.put(column, DataGuardListener.cut(value, column));
        }
        return this;
    }

    /** Writes the expression {@code value} into {@code column} ({@code DSL.currentLocalDateTime()}). */
    public <C> NewColumns<E> putExpression(Field<C> column, Field<C> value) {
        this.values.put(column, Objects.requireNonNull(value, "value"));
        return this;
    }

    /** Writes {@code NULL} into {@code column}, which it would not take by default. */
    public NewColumns<E> setNull(Field<?> column) {
        this.values.put(column, null);
        return this;
    }

    /** The INSERT of the columns written, for what follows it: {@code returning(...)}, {@code onConflict(...)}. */
    public InsertSetMoreStep<?> insert() {
        return this.dsl.insertInto(this.table)
                .set(this.values);
    }

    /** Runs the INSERT, and answers how many rows it wrote. */
    public int execute() {
        return insert().execute();
    }
}
