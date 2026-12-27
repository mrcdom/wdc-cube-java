package br.com.wdc.framework.jooq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.jooq.DSLContext;
import org.jooq.JoinType;
import org.jooq.SelectQuery;
import org.jooq.Table;

import br.com.wdc.framework.domain.repository.QueryAmbient;

/**
 * Building context of a query: manages unique aliases, gives access to the {@link DSLContext} and to the
 * {@link QueryAmbient ambient} values the query was asked with.
 *
 * <p>
 * One context serves the whole statement — the root query and every subselect of it — so no two table instances of the
 * statement share an alias, and every callback of the mapping reads the same ambient.
 * </p>
 *
 * <p>
 * The {@code DSLContext} is <b>injected</b> (not read from a global holder), so that each application supplies its own —
 * see {@code JsonQueryBuilder.setDSLContextSupplier}.
 * </p>
 */
public class QueryContext {

    private final DSLContext jooq;
    private final QueryAmbient ambient;
    private int uniqueInt;

    /** The joins asked for, per join and per alias of the row's table: the joined table. */
    private final Map<JsonJoin<?, ?>, Map<String, Table<?>>> joined = new IdentityHashMap<>();
    /** The select that reads each table (by alias), once it is known: the joins asked for it go to its {@code FROM}. */
    private final Map<String, SelectQuery<?>> readers = new HashMap<>();
    /** The joins asked for a table whose select is not known yet, by alias. */
    private final Map<String, List<JsonJoin.Spec<?>>> pending = new HashMap<>();

    public QueryContext(DSLContext jooq) {
        this(jooq, null);
    }

    /** @param ambient the values the query was asked with; {@code null} when it was asked without */
    public QueryContext(DSLContext jooq, QueryAmbient ambient) {
        this.jooq = jooq;
        this.ambient = ambient;
    }

    public String alias(String name) {
        return name + nextUniqueInt();
    }

    public int nextUniqueInt() {
        return ++uniqueInt;
    }

    public DSLContext dsl() {
        return jooq;
    }

    /** Whether the query was asked with ambient values. */
    public boolean hasAmbient() {
        return ambient != null;
    }

    /**
     * The ambient values the query was asked with.
     *
     * @throws IllegalStateException when the query was asked without them: a mapping that reads them cannot guess
     */
    public QueryAmbient ambient() {
        if (ambient == null) {
            throw new IllegalStateException(
                    "the mapping reads the query ambient, and the query was asked without one (withAmbient)");
        }
        return ambient;
    }

    /**
     * The ambient values the query was asked with, as the application's own type.
     *
     * @throws IllegalStateException when the query was asked without them, or with values of another type
     */
    public <A extends QueryAmbient> A ambient(Class<A> type) {
        var values = ambient();
        if (!type.isInstance(values)) {
            throw new IllegalStateException("the mapping reads the query ambient as " + type.getName()
                    + ", and the query was asked with " + values.getClass().getName());
        }
        return type.cast(values);
    }

    // :: Joins on demand

    /**
     * The table the join brings to the given row's table, joined ({@code LEFT JOIN … ON …}) to the select that reads
     * that table — once, however many times it is asked for. See {@link JsonJoin}.
     *
     * <p>
     * The mapping's selects take the joins (the root's, the slice's, the count's, a collection's, an aggregate's); a
     * statement built by hand takes them with {@link #attachJoins}.
     * </p>
     */
    @SuppressWarnings("unchecked")
    public <T extends Table<?>, J extends Table<?>> J join(T table, JsonJoin<T, J> join) {
        var byTable = joined.computeIfAbsent(join, k -> new HashMap<>());
        var alias = table.getName();
        var known = byTable.get(alias);
        if (known != null) {
            return (J) known;
        }
        var spec = join.build(table, this, alias + "_" + join.name());
        byTable.put(alias, spec.table());
        var reader = readers.get(alias);
        if (reader != null) {
            reader.addJoin(spec.table(), JoinType.LEFT_OUTER_JOIN, spec.on());
        } else {
            pending.computeIfAbsent(alias, k -> new ArrayList<>())
                    .add(spec);
        }
        return spec.table();
    }

    /**
     * Says which select reads the table: the joins asked for it ({@link #join}), before and after, go to that select's
     * {@code FROM}, joined to its last item. Returns the select.
     */
    public <Q extends SelectQuery<?>> Q attachJoins(Q query, Table<?> table) {
        var alias = table.getName();
        readers.put(alias, query);
        var waiting = pending.remove(alias);
        if (waiting != null) {
            for (var spec : waiting) {
                query.addJoin(spec.table(), JoinType.LEFT_OUTER_JOIN, spec.on());
            }
        }
        return query;
    }

    /**
     * Refuses a statement with a join asked for a table that no select of it reads: its columns would refer to an alias
     * the statement does not declare.
     *
     * @throws IllegalStateException naming the table and the join
     */
    public void checkJoins() {
        for (var e : pending.entrySet()) {
            var names = e.getValue()
                    .stream()
                    .map(spec -> spec.table()
                            .getName())
                    .toList();
            throw new IllegalStateException(
                    "joined " + String.join(", ", names) + " to " + e.getKey()
                            + ", which no select of the statement reads (attachJoins)");
        }
    }
}
