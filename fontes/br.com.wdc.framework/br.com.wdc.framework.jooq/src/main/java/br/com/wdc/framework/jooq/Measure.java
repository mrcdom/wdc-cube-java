package br.com.wdc.framework.jooq;

import java.util.List;

import br.com.wdc.framework.domain.exception.InvalidRequestException;

/**
 * One value computed per group of an aggregate ({@link AggregateSpec}): a function over a field of the mapping, by its
 * name ({@code "price"}), or over an expression of its table ({@code (t, ctx) -> t.PRICE.mul(t.QUANTITY)}).
 *
 * <ul>
 * <li>{@link #count()}: the rows of the group;</li>
 * <li>{@link #countDistinct}: the distinct values in the group, nulls aside;</li>
 * <li>{@link #sum}, {@link #avg}, {@link #min}, {@link #max}: over the values, nulls aside, and {@code null} when there
 * is none. A sum of whole numbers is a {@code Long}, of a decimal a {@code BigDecimal}, of anything else a
 * {@code Double}; an average is a {@code Double}; a minimum and a maximum read as the field reads;</li>
 * <li>{@link #sumOf}: the sum of several fields of each row, a field without a value counting 0 — the sum of their
 * sums, as one measure that orders the groups; {@code null} when no row has a value in any of them;</li>
 * <li>{@link #first}, {@link #last}: the value in the row with the lowest (highest) {@code by} — the rows with no
 * {@code by} aside, {@code null} when none has one. A tie on {@code by} answers the value of any of the tied rows.</li>
 * </ul>
 *
 * <p>
 * A measure is immutable: {@link #filtered} and {@link #withScale} answer a copy.
 * </p>
 *
 * @param <T> the mapping's table
 */
public final class Measure<T> {

    /** The functions a measure computes over the rows of a group. */
    public enum Function {
        COUNT, COUNT_DISTINCT, SUM, SUM_OF, AVG, MIN, MAX, FIRST, LAST
    }

    /** What a measure is over: a field of the mapping by name, or an expression of its table. */
    record Source<T>(String field, JsonQuery.Column<T, ?> expression) {

        static <T> Source<T> of(String field) {
            if (field == null || field.isEmpty()) {
                throw new InvalidRequestException("aggregate: a measure needs the name of a field");
            }
            return new Source<>(field, null);
        }

        static <T> Source<T> of(JsonQuery.Column<T, ?> expression) {
            if (expression == null) {
                throw new InvalidRequestException("aggregate: a measure needs an expression");
            }
            return new Source<>(null, expression);
        }
    }

    private final Function function;
    private final Source<T> over;
    private final List<Source<T>> of;
    private final Source<T> by;
    private final Integer scale;
    private final JsonQuery.Conditions<T> where;

    private Measure(Function function, Source<T> over, List<Source<T>> of, Source<T> by, Integer scale,
            JsonQuery.Conditions<T> where) {
        this.function = function;
        this.over = over;
        this.of = of;
        this.by = by;
        this.scale = scale;
        this.where = where;
    }

    private static <T> Measure<T> of(Function function, Source<T> over) {
        return new Measure<>(function, over, List.of(), null, null, null);
    }

    /** {@code count(*)}: the rows of the group. */
    public static <T> Measure<T> count() {
        return of(Function.COUNT, null);
    }

    /** {@code count(DISTINCT x)}: the distinct non-null values of the field in the group. */
    public static <T> Measure<T> countDistinct(String field) {
        return of(Function.COUNT_DISTINCT, Source.of(field));
    }

    /** {@code count(DISTINCT x)} over an expression of the table. */
    public static <T> Measure<T> countDistinct(JsonQuery.Column<T, ?> expression) {
        return of(Function.COUNT_DISTINCT, Source.of(expression));
    }

    /** {@code sum(x)} of the field. */
    public static <T> Measure<T> sum(String field) {
        return of(Function.SUM, Source.of(field));
    }

    /** {@code sum(x)} over an expression of the table. */
    public static <T> Measure<T> sum(JsonQuery.Column<T, ?> expression) {
        return of(Function.SUM, Source.of(expression));
    }

    /** {@code sum(coalesce(x, 0) + coalesce(y, 0))} over the rows with a value in any of the fields. */
    public static <T> Measure<T> sumOf(String... fields) {
        if (fields.length == 0) {
            throw new InvalidRequestException("aggregate: sumOf needs at least one field");
        }
        var sources = java.util.Arrays.stream(fields)
                .map(Source::<T>of)
                .toList();
        return new Measure<>(Function.SUM_OF, null, sources, null, null, null);
    }

    /** {@link #sumOf(String...)} over expressions of the table. */
    @SafeVarargs
    public static <T> Measure<T> sumOf(JsonQuery.Column<T, ?>... expressions) {
        if (expressions.length == 0) {
            throw new InvalidRequestException("aggregate: sumOf needs at least one field");
        }
        var sources = java.util.Arrays.stream(expressions)
                .map(Source::of)
                .toList();
        return new Measure<>(Function.SUM_OF, null, sources, null, null, null);
    }

    /** {@code avg(x)} of the field, as a {@code Double}. */
    public static <T> Measure<T> avg(String field) {
        return of(Function.AVG, Source.of(field));
    }

    /** {@code avg(x)} over an expression of the table. */
    public static <T> Measure<T> avg(JsonQuery.Column<T, ?> expression) {
        return of(Function.AVG, Source.of(expression));
    }

    /** {@code min(x)} of the field, read as the field reads. */
    public static <T> Measure<T> min(String field) {
        return of(Function.MIN, Source.of(field));
    }

    /** {@code min(x)} over an expression of the table. */
    public static <T> Measure<T> min(JsonQuery.Column<T, ?> expression) {
        return of(Function.MIN, Source.of(expression));
    }

    /** {@code max(x)} of the field, read as the field reads. */
    public static <T> Measure<T> max(String field) {
        return of(Function.MAX, Source.of(field));
    }

    /** {@code max(x)} over an expression of the table. */
    public static <T> Measure<T> max(JsonQuery.Column<T, ?> expression) {
        return of(Function.MAX, Source.of(expression));
    }

    /** The value of {@code field} in the row with the lowest {@code by}, read as the field reads. */
    public static <T> Measure<T> first(String field, String by) {
        return new Measure<>(Function.FIRST, Source.of(field), List.of(), Source.of(by), null, null);
    }

    /** {@link #first(String, String)} over expressions of the table. */
    public static <T> Measure<T> first(JsonQuery.Column<T, ?> expression, JsonQuery.Column<T, ?> by) {
        return new Measure<>(Function.FIRST, Source.of(expression), List.of(), Source.of(by), null, null);
    }

    /** The value of {@code field} in the row with the highest {@code by}, read as the field reads. */
    public static <T> Measure<T> last(String field, String by) {
        return new Measure<>(Function.LAST, Source.of(field), List.of(), Source.of(by), null, null);
    }

    /** {@link #last(String, String)} over expressions of the table. */
    public static <T> Measure<T> last(JsonQuery.Column<T, ?> expression, JsonQuery.Column<T, ?> by) {
        return new Measure<>(Function.LAST, Source.of(expression), List.of(), Source.of(by), null, null);
    }

    /**
     * The measure over the rows of its group that also meet {@code where} ({@code FILTER (WHERE …)}); the groups are the
     * same. A group none of whose rows meet it answers as over no row: a count 0, the others {@code null}.
     */
    public Measure<T> filtered(JsonQuery.Conditions<T> where) {
        return new Measure<>(function, over, of, by, scale, where);
    }

    /** A sum, sum of fields or average rounded to this many decimal places, as a {@code BigDecimal}. */
    public Measure<T> withScale(int decimals) {
        if (function != Function.SUM && function != Function.SUM_OF && function != Function.AVG) {
            throw new InvalidRequestException("aggregate: only a sum or an average takes a scale, not " + function);
        }
        return new Measure<>(function, over, of, by, decimals, where);
    }

    public Function function() {
        return function;
    }

    Source<T> over() {
        return over;
    }

    List<Source<T>> of() {
        return of;
    }

    Source<T> by() {
        return by;
    }

    Integer scale() {
        return scale;
    }

    JsonQuery.Conditions<T> where() {
        return where;
    }
}
