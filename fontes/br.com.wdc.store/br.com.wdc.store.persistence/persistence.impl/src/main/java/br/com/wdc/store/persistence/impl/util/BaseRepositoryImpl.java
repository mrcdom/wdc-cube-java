package br.com.wdc.store.persistence.impl.util;

import java.math.BigDecimal;

import org.jooq.DSLContext;

import br.com.wdc.framework.domain.criteria.Criteria;
import br.com.wdc.framework.domain.criteria.Criterion;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.store.persistence.impl.StoreDSLContext;

public class BaseRepositoryImpl {

    protected static DSLContext dsl() {
        return StoreDSLContext.current();
    }

    /**
     * A {@code NUMERIC} column's value.
     *
     * @throws InvalidRequestException for NaN or an infinity, which no {@code NUMERIC} holds
     */
    protected static BigDecimal decimal(Double value) {
        if (value == null) {
            return null;
        }
        if (!Double.isFinite(value)) {
            throw new InvalidRequestException("A number must be finite: " + value);
        }
        return BigDecimal.valueOf(value);
    }

    /**
     * Refuses a delete whose criteria set none of the entity's own fields ({@link Criteria#criterions()}): they would
     * translate to no condition, and the DELETE would take every row. A field added to the criteria counts from the
     * start. Alternative groups alone do not count, as a group that filters nothing translates to no condition too.
     * Which rows a delete may take, and for whom, is the rule of the action that asks.
     */
    protected static void requireFilter(String entity, Criteria criteria) {
        if (criteria == null || criteria.criterions()
                .stream()
                .noneMatch(Criterion::isSet)) {
            throw new InvalidRequestException("delete of " + entity + " without any criterion");
        }
    }

    /** The key of a lookup that needs one: {@code null} is the caller's mistake, the same in-process and remotely. */
    protected static <K> K requireKey(K key, String what) {
        if (key == null) {
            throw new InvalidRequestException(what + " without the key");
        }
        return key;
    }
}
