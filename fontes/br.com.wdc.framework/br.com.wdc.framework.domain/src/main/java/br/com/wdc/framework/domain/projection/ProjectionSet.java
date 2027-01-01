package br.com.wdc.framework.domain.projection;

import java.io.Serializable;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.Collections;

import br.com.wdc.framework.commons.util.HasCriteria;
import br.com.wdc.framework.commons.util.HasSlice;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.repository.RowCap;

/**
 * Projection collection of a 1:N relation — carries the projected bean (its one element, the item's shape), the child
 * entity's criteria and, optionally, the slice to apply. It does not change: {@link #withLimit} and
 * {@link #withOffset} answer a copy.
 *
 * <p>
 * The criteria also carries the {@code OrderBy}, which is where the order comes from. <b>Asking for an order here is not
 * pointless</b>: the set read from the query is a {@code LinkedHashSet}, which preserves insertion order — it is this
 * class, the projection one, that holds a single element and needs no ordering.
 * </p>
 */
public final class ProjectionSet<E> extends AbstractSet<E> implements HasCriteria, HasSlice, Serializable {

    private static final long serialVersionUID = 6928480631349456496L;

    private final E bean;

    private final transient Object criteria;

    private final transient Integer limit;

    private final transient Integer offset;

    public ProjectionSet(E bean, Object criteria) {
        this(bean, criteria, null, null);
    }

    /**
     * @param limit  the most child rows to bring, at most {@link RowCap#MAX_ROWS}, or {@code null} for all; order
     *               them too, or the cut is arbitrary
     * @param offset the child rows to skip, or {@code null} for none; order them too, or the skip is arbitrary
     * @throws InvalidRequestException for a negative slice, or a limit above {@link RowCap#MAX_ROWS}
     */
    public ProjectionSet(E bean, Object criteria, Integer limit, Integer offset) {
        if (limit != null && limit < 0) {
            throw new InvalidRequestException("'limit' of a collection must not be negative");
        }
        // a collection follows the cap of a query: what a fetch refuses at the top is not asked one level down
        if (limit != null && limit > RowCap.MAX_ROWS) {
            throw new InvalidRequestException("'limit' of a collection above the maximum of " + RowCap.MAX_ROWS
                    + " rows");
        }
        if (offset != null && offset < 0) {
            throw new InvalidRequestException("'offset' of a collection must not be negative");
        }
        this.bean = bean;
        this.criteria = criteria;
        this.limit = limit;
        this.offset = offset;
    }

    @Override
    public Object getCriteria() {
        return criteria;
    }

    @Override
    public Integer getLimit() {
        return limit;
    }

    /** A copy with the most child rows to bring. Order them too, or the cut is arbitrary. */
    public ProjectionSet<E> withLimit(Integer limit) {
        return new ProjectionSet<>(bean, criteria, limit, offset);
    }

    @Override
    public Integer getOffset() {
        return offset;
    }

    /** A copy with the child rows to skip before starting. Order them too, or the skip is arbitrary. */
    public ProjectionSet<E> withOffset(Integer offset) {
        return new ProjectionSet<>(bean, criteria, limit, offset);
    }

    @Override
    public int size() {
        return 1;
    }

    @Override
    public Iterator<E> iterator() {
        return Collections.singletonList(bean)
                .iterator();
    }
}
