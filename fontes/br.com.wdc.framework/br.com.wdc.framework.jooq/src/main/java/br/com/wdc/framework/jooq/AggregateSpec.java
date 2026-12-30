package br.com.wdc.framework.jooq;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import org.jooq.Condition;
import org.jooq.Field;

import br.com.wdc.framework.domain.exception.InvalidRequestException;

/**
 * What to aggregate over a mapping ({@link JsonQuery#aggregate}): the rows its conditions select, grouped by keys, with
 * one value per measure.
 *
 * <pre>
 * var rows = QUERY.withAmbient(ambient)
 *         .aggregate(new AggregateSpec&lt;EnSale&gt;()
 *                 .groupBy("day", (t, ctx) -&gt; DSL.cast(t.SOLD_AT, SQLDataType.DATE))
 *                 .measure("total", Measure.sum("amount"))
 *                 .measure("sales", Measure.count())
 *                 .where((t, ctx) -&gt; applyConditions(t, criteria))
 *                 .orderBy("total", true)
 *                 .limit(10));
 * </pre>
 *
 * <p>
 * With group keys, one result per group (a null key is a group of its own), none over no row; without, one result,
 * also over no row. A key or measure over a name that is not a scalar field of the mapping, a name declared twice, an
 * order by a name that is neither, or a limit that is not positive is refused ({@code InvalidRequestException}).
 * </p>
 *
 * @param <T> the mapping's table
 */
public final class AggregateSpec<T> {

    /** One key of the order of the results: a group key or a measure, by name. */
    public record Order(String by, boolean desc) {
    }

    private final Map<String, Measure.Source<T>> groups = new LinkedHashMap<>();
    private final Map<String, Measure<T>> measures = new LinkedHashMap<>();
    private JsonQuery.Conditions<T> where;
    private Function<Map<String, Field<?>>, Condition> having;
    private final List<Order> orderBy = new ArrayList<>();
    private Integer limit;
    private final List<String> per = new ArrayList<>();

    /** A group key over a field of the mapping, by its name, read as the field reads. */
    public AggregateSpec<T> groupBy(String name, String field) {
        declare(name);
        groups.put(name, Measure.Source.of(field));
        return this;
    }

    /** A group key over an expression of the table (a period of a date, a {@code CASE} of ranges). */
    public AggregateSpec<T> groupBy(String name, JsonQuery.Column<T, ?> expression) {
        declare(name);
        groups.put(name, Measure.Source.of(expression));
        return this;
    }

    /** A value computed per group. */
    public AggregateSpec<T> measure(String name, Measure<T> measure) {
        declare(name);
        measures.put(name, measure);
        return this;
    }

    /** The conditions of the rows: typically the repository's translation of its criteria. */
    public AggregateSpec<T> where(JsonQuery.Conditions<T> where) {
        this.where = where;
        return this;
    }

    /** {@code HAVING}, over the expressions of the group keys and the measures, by name. */
    public AggregateSpec<T> having(Function<Map<String, Field<?>>, Condition> having) {
        this.having = having;
        return this;
    }

    /**
     * The next key of the order of the results, ascending with the nulls last, descending with the nulls first. By
     * default, by the group keys in their order; the group keys the order does not name follow it, so the order is
     * total.
     */
    public AggregateSpec<T> orderBy(String name, boolean desc) {
        orderBy.add(new Order(name, desc));
        return this;
    }

    /** {@link #orderBy(String, boolean)}, ascending. */
    public AggregateSpec<T> orderBy(String name) {
        return orderBy(name, false);
    }

    /** The first groups only, in the order (a top-N); none: every group. */
    public AggregateSpec<T> limit(int limit) {
        if (limit < 1) {
            throw new InvalidRequestException("aggregate: the limit must be a positive integer, not " + limit);
        }
        this.limit = limit;
        return this;
    }

    /**
     * Group keys the limit counts within: the first {@code limit} groups of each value of these keys
     * ({@code row_number() OVER (PARTITION BY …)}), in the order — a top-N inside each group of an outer key.
     */
    public AggregateSpec<T> per(String... keys) {
        per.addAll(List.of(keys));
        return this;
    }

    /**
     * What every name the query gives its own steps (the grouped table, the rank, the ranked table) starts with, in any
     * case: a key or a measure cannot start with it, so a step added later needs no new list.
     */
    static final String RESERVED_PREFIX = "agg_";

    private void declare(String name) {
        if (name == null || name.isEmpty()) {
            throw new InvalidRequestException("aggregate: a key or a measure needs a name");
        }
        if (name.regionMatches(true, 0, RESERVED_PREFIX, 0, RESERVED_PREFIX.length())) {
            throw new InvalidRequestException("aggregate: a name starting with " + RESERVED_PREFIX
                    + " is the query's own: " + name);
        }
        // a database folds an unquoted name's case, so two names that differ only in it are one column
        var same = Stream.concat(groups.keySet()
                .stream(), measures.keySet()
                        .stream())
                .filter(name::equalsIgnoreCase)
                .findFirst();
        if (same.isPresent()) {
            throw new InvalidRequestException(same.get()
                    .equals(name) ? "aggregate: a name is declared twice: " + name
                            : "aggregate: " + name + " differs from " + same.get()
                                    + " only in case, which a database does not tell apart");
        }
    }

    Map<String, Measure.Source<T>> groups() {
        return groups;
    }

    Map<String, Measure<T>> measures() {
        return measures;
    }

    JsonQuery.Conditions<T> where() {
        return where;
    }

    Function<Map<String, Field<?>>, Condition> having() {
        return having;
    }

    List<Order> orderBy() {
        return orderBy;
    }

    Integer limit() {
        return limit;
    }

    /**
     * The {@code per} keys, checked: with a limit, each a group key, none twice, and not every one of them.
     *
     * @throws InvalidRequestException otherwise
     */
    List<String> per() {
        if (per.isEmpty()) {
            return List.of();
        }
        if (limit == null) {
            throw new InvalidRequestException("aggregate: per counts a limit within groups, and there is no limit");
        }
        for (var key : per) {
            if (!groups.containsKey(key)) {
                throw new InvalidRequestException("aggregate: per names " + key + ", which is not a group key");
            }
        }
        if (new java.util.HashSet<>(per).size() != per.size()) {
            throw new InvalidRequestException("aggregate: per names a key twice");
        }
        if (per.size() >= groups.size()) {
            throw new InvalidRequestException(
                    "aggregate: per names every group key, so each group would be its own");
        }
        return List.copyOf(per);
    }
}
