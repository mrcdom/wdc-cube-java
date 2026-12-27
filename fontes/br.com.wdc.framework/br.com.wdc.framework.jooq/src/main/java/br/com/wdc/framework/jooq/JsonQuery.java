package br.com.wdc.framework.jooq;

import java.util.Collection;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.SelectJoinStep;
import org.jooq.SelectQuery;
import org.jooq.SortField;
import org.jooq.Table;

import com.google.gson.stream.JsonReader;

import br.com.wdc.framework.domain.pagination.Counted;
import br.com.wdc.framework.domain.repository.DistinctValues;
import br.com.wdc.framework.domain.repository.QueryAmbient;

/**
 * Built instance, ready for use.
 *
 * @param <B> bean type
 * @param <T> schema table type
 */
public interface JsonQuery<B, T extends Table<?>> {

    // :: The mapping's callbacks, in the query's context

    /** A column of the table, read in the query's context: {@code (table, ctx) -> column}. */
    @FunctionalInterface
    interface Column<T, X> {
        Field<? extends X> of(T table, QueryContext ctx);
    }

    /** What a statement adds to the select that reads the table: its conditions, its order, its slice. */
    @FunctionalInterface
    interface Where<T, R extends Record> {
        void accept(T table, SelectJoinStep<R> query, QueryContext ctx);
    }

    /** The conditions on the table's rows, for a statement that reads them more than once (the rows and their count). */
    @FunctionalInterface
    interface Conditions<T> {
        Condition of(T table, QueryContext ctx);
    }

    /** The order of the table's rows. */
    @FunctionalInterface
    interface Order<T> {
        List<SortField<?>> of(T table, QueryContext ctx);
    }

    // :: The ambient

    /** The ambient values this query's statements are asked with; {@code null} when none. */
    QueryAmbient ambient();

    /**
     * This query, its statements asked with the given ambient values: the mapping's callbacks read them from the
     * context ({@link QueryContext#ambient(Class)}). The mapping is static, shared by every request; the values are the
     * request's.
     */
    JsonQuery<B, T> withAmbient(QueryAmbient ambient);

    /** A context with this query's ambient values, for a statement built by hand (a count, a write's conditions). */
    QueryContext newContext();

    /** Creates an empty bean. */
    B newBean();

    /**
     * Creates a projection bean with ALL fields set (non-null sentinel). Passing this bean to {@link #fetchOne} /
     * {@link #fetchToList} selects every column.
     */
    B newProjectionBean();

    /**
     * Creates a full projection bean and lets the caller "null out" unwanted fields. Fields set to {@code null} in the
     * callback will NOT be included in the SELECT.
     */
    B newProjectionBean(Consumer<B> adapt);

    /** Creates a new schema table instance with an alias. */
    T newTable(String alias);

    /** Builds the SELECT query (without executing it). */
    SelectQuery<Record1<String>> select(B prjBean,
            BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause);

    /** Builds the SELECT query with a context and an aggregation flag (internal use). */
    SelectQuery<Record1<String>> select(QueryContext ctx, B prjBean,
            BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause, boolean isAgg);

    /** Whether this query knows how to translate the {@code OrderBy} of its criteria. */
    boolean hasOrdering();

    /** Translates the criteria's {@code OrderBy} into {@code ORDER BY}, against the given table. */
    default List<SortField<?>> orderingOf(T table, Object criteria) {
        return orderingOf(table, criteria, newContext());
    }

    /** Translates the criteria's {@code OrderBy} into {@code ORDER BY}, against the given table, in the context. */
    List<SortField<?>> orderingOf(T table, Object criteria, QueryContext ctx);

    /**
     * Builds the aggregated SELECT of a child collection, ordered and/or sliced.
     *
     * <p>
     * <b>Ordering and slicing do not fit the aggregated form.</b> The collection comes out of a
     * {@code SELECT json_arrayagg(proj) FROM child WHERE ...}; an {@code ORDER BY} there would apply to the query that
     * has already aggregated. The way out is to order and slice <b>before</b> aggregating, in a derived table.
     * </p>
     *
     * <p>
     * <b>The order is a function of the table</b>, not a ready-made list: the child table instance — with the unique
     * alias of that query — exists only in here.
     * </p>
     *
     * @param order  translates the criteria into {@code ORDER BY}; {@code null} leaves the order to the database
     * @param limit  maximum number of rows, or {@code null}
     * @param offset rows to skip, or {@code null}
     */
    SelectQuery<Record1<String>> selectOrdered(QueryContext ctx, B prjBean,
            BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause,
            Function<T, List<SortField<?>>> order, Integer limit, Integer offset);

    /** Generates the JSON projection field for the table. */
    Field<String> projection(QueryContext ctx, T jooqTable, B prjBean);

    /**
     * Whether the projection asks for any field outside the given list.
     *
     * <p>
     * Serves the foreign key shortcut: when the association's projection asks for nothing beyond the key, the value is
     * already in the current row's column, and the subselect to the other side can be skipped.
     * </p>
     */
    boolean projectsBeyond(B prjBean, Collection<String> fields);

    /** Parses a JSON string into a bean. */
    B parseJson(String json);

    /** Parses JSON from a reader into a bean. */
    B parseJson(JsonReader jsonReader);

    /** Executes and returns a single bean (or null). */
    B fetchOne(B prjBean, BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause);

    /** Executes and returns a (lazy) stream. */
    Stream<B> fetch(B prjBean, BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause);

    /** Executes and returns a materialized list. */
    List<B> fetchToList(B prjBean, BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause);

    /** Counts records. */
    int fetchCount(BiConsumer<T, SelectJoinStep<Record1<Integer>>> whereClause);

    // :: The same, the clause in the query's context

    /** {@link #select(Object, BiConsumer)}, the clause in the query's context. */
    SelectQuery<Record1<String>> select(B prjBean, Where<T, Record1<String>> whereClause);

    /** {@link #fetchOne(Object, BiConsumer)}, the clause in the query's context. */
    B fetchOne(B prjBean, Where<T, Record1<String>> whereClause);

    /** {@link #fetch(Object, BiConsumer)}, the clause in the query's context. */
    Stream<B> fetch(B prjBean, Where<T, Record1<String>> whereClause);

    /** {@link #fetchToList(Object, BiConsumer)}, the clause in the query's context. */
    List<B> fetchToList(B prjBean, Where<T, Record1<String>> whereClause);

    /** {@link #fetchCount(BiConsumer)}, the clause in the query's context. */
    int fetchCount(Where<T, Record1<Integer>> whereClause);

    /**
     * The slice of the rows the conditions select, in the order, with how many rows they select in all, in one
     * statement: the count is an uncorrelated subquery of the slice's select list, which the database runs once and
     * plans apart from the slice — an index-only count, and a slice that can still stop after its last row. When no row
     * comes back and rows were skipped (the slice starts past the last one), the count is asked again, alone.
     *
     * @param order  the order of the rows; {@code null} leaves it to the database
     * @param offset rows to skip, {@code 0} for none
     * @param limit  rows to return at most, {@code 0} for no limit
     */
    Counted<B> fetchAndCount(B prjBean, Conditions<T> where, Order<T> order, int offset, int limit);

    /**
     * The rows the spec's conditions select, grouped by its keys, with one value per measure, in its order: see
     * {@link AggregateSpec} and {@link Measure}.
     *
     * @throws br.com.wdc.framework.domain.exception.InvalidRequestException if the spec does not hold together
     */
    List<AggregateRow> aggregate(AggregateSpec<T> spec);

    /**
     * The values of a scalar field of the mapping in the rows the conditions select, with how many rows hold each, by
     * the rule every backend shares ({@link DistinctValues}): for a filter panel and an autocomplete.
     *
     * @param field the field, as the mapping names it
     * @throws br.com.wdc.framework.domain.exception.InvalidRequestException if the options do not hold together, or the
     *         field cannot be read this way (a date and time, a binary)
     */
    DistinctValues distinctValues(String field, Conditions<T> where, DistinctValues.Options options);
}
