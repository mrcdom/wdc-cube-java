package br.com.wdc.framework.domain.criteria;

import java.util.List;
import java.util.function.Consumer;

/**
 * Contract shared by every {@code XxxCriteria}: exposes the filterable fields as a list.
 *
 * <p>
 * It exists so that translating the criteria into a condition is written <b>once</b>. Without it, each entity needs one
 * {@code if} per field, and every new operator means rewriting that block in every entity. With the list, the core
 * walks the provided fields and all that is left for each entity is to say which column matches each name.
 * </p>
 *
 * <p>
 * The order is the declaration order in the criteria, and it is the order in which the conditions enter the
 * {@code AND} — hence predictable in the generated SQL.
 * </p>
 */
public interface Criteria {

    /**
     * The fields that were actually instantiated.
     *
     * <p>
     * A field is only created when someone asks for it, so this list holds the touched ones — set or not. Telling
     * "touched" from "filters" is done with {@link Criterion#isSet()}, and is the translator's responsibility.
     * </p>
     */
    List<Criterion<?, ?>> criterions();

    /**
     * The alternative groups: the criteria matches when its own fields match <b>and</b> at least one group matches.
     *
     * <p>
     * The fields of a criteria always join with {@code AND}, and {@code or()} only joins the requests of a single field.
     * A disjunction across fields — "my purchases, or the ones of my store" — needs groups: each one is a criteria of
     * the same entity, with its fields in {@code AND}, and the groups join with {@code OR}. A group may have groups of
     * its own. An empty list means no alternative; a group with no field set matches every row.
     * </p>
     *
     * <p>
     * Only the filter fields of a group count: its projection and its ordering are ignored, since the query has one of
     * each, and they belong to the outer criteria.
     * </p>
     *
     * <p>
     * <b>The groups are for code on the server</b> — the data policy uses them to restrict the rows a role reaches —
     * and criteria do not travel: a client asks through an action, whose request carries the values the server makes
     * the criteria from. A disjunction chosen by the client would be any tree of {@code OR}s over any columns; what a
     * client needs, a term searched in several columns, is a criteria field of its own, translated by the repository.
     * </p>
     */
    List<? extends Criteria> anyOf();

    /**
     * Runs a condition on one of a criteria's fields and answers the criteria: the body of a field's
     * {@code withXxx(condition)}, so a fluent declaration sets every field by its {@code withXxx}.
     *
     * <pre>{@code
     * public PurchaseCriteria withBuyDate(Consumer<ComparableCriterion<PurchaseCriteria, OffsetDateTime>> condition) {
     *     return Criteria.with(this, buyDate, condition);
     * }
     *
     * new PurchaseCriteria()
     *         .withBuyDate(buyDate -> buyDate.ge(start))
     *         .withBuyDate(buyDate -> buyDate.lt(end))
     * }</pre>
     */
    static <C, X> C with(C criteria, X criterion, Consumer<? super X> condition) {
        condition.accept(criterion);
        return criteria;
    }

    /**
     * A copy of the criteria without the named fields: in it those fields filter nothing, the rest as it is. The
     * criteria itself does not change.
     *
     * <p>
     * It is the slice of a filter panel's field: the values a filter offers are those of the rows the <b>other</b>
     * filters leave, or the field would only offer the values already chosen. Hand it to {@code distinctValues}:
     * </p>
     *
     * <pre>
     * repository.distinctValues("state", Criteria.without(criteria, "state"), DistinctValues.Options.limit(100));
     * </pre>
     *
     * <p>
     * A name is that of the criterion ({@link Criterion#name()}); every request on the field goes, {@code ne} included.
     * <b>The alternative groups ({@link #anyOf()}) are kept whole</b>: they are the server's restrictions, such as the
     * rows a role reaches, and dropping a field from them would offer values outside them. The projection, the order and
     * every other value of the criteria are kept as well.
     * </p>
     *
     * <p>
     * The copy is made by the criteria's constructor without arguments, and its other fields copied as they are. The
     * class is read by reflection only the first time one of it is copied.
     * </p>
     *
     * @throws IllegalArgumentException if a name is not one of the criteria's fields, or the criteria has no
     *         constructor without arguments
     */
    static <C extends Criteria> C without(C criteria, String... names) {
        return CriteriaCopy.without(criteria, names);
    }
}
