package br.com.wdc.framework.jooq;

import org.jooq.Condition;
import org.jooq.Table;

/**
 * A table joined to the rows of a mapping <b>on demand</b>: only the statements whose column getters, conditions or
 * orderings ask for it ({@link QueryContext#join}) read it, through a {@code LEFT JOIN} of the select that reads the
 * row — the root's, the slice's, the count's, a collection's, an aggregate's. Asked twice for the same row, it is joined
 * once.
 *
 * <p>
 * Where a correlated subquery is evaluated once per row (a sort key on another table, a sum over a child table), a join
 * lets the database read the other side once: a hash join to a small table, or a derived table aggregated once
 * ({@code LEFT JOIN (SELECT product_id, sum(quantity) … GROUP BY product_id) s}) instead of one sum per row. It pays when
 * the expression filters or orders many rows; to project the few rows of a page, the correlated form usually stays
 * cheaper.
 * </p>
 *
 * <pre>
 * static final JsonJoin&lt;EnProduct, EnCategory&gt; CATEGORY = new JsonJoin&lt;&gt;("category", (t, ctx, alias) -&gt; {
 *     var c = EN_CATEGORY.as(alias);
 *     return new JsonJoin.Spec&lt;&gt;(c, c.ID.eq(t.CATEGORY_ID));
 * });
 *
 * // in an ordering (or a condition, or a column getter) of the products' mapping
 * var c = ctx.join(t, CATEGORY);
 * return List.of(c.NAME.asc(), t.ID.asc());
 * </pre>
 *
 * <p>
 * The join is a {@code LEFT JOIN}: the row stays when the other side has nothing, and the joined columns read
 * {@code NULL}. It must not multiply the rows — join by a key of the other side (a table's primary key, a derived table
 * grouped by the correlated column).
 * </p>
 *
 * @param <T> the table of the mapping's row
 * @param <J> the joined table
 */
public final class JsonJoin<T extends Table<?>, J extends Table<?>> {

    /** What the join adds to the query: {@code LEFT JOIN <table> ON <on>}. */
    public record Spec<J extends Table<?>>(J table, Condition on) {
    }

    /** The joined table under the given alias and its correlation with the row; it may read the query's ambient. */
    @FunctionalInterface
    public interface Build<T, J extends Table<?>> {
        Spec<J> of(T table, QueryContext ctx, String alias);
    }

    private final String name;
    private final Build<T, J> build;

    /** @param name names the join: its alias is the row's alias followed by it ({@code p2_category}) */
    public JsonJoin(String name, Build<T, J> build) {
        this.name = name;
        this.build = build;
    }

    public String name() {
        return name;
    }

    Spec<J> build(T table, QueryContext ctx, String alias) {
        return build.of(table, ctx, alias);
    }
}
