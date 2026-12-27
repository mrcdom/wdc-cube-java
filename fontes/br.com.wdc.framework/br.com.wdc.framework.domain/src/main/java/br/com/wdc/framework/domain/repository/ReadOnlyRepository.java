package br.com.wdc.framework.domain.repository;

import java.util.List;

import br.com.wdc.framework.domain.pagination.Counted;
import br.com.wdc.framework.domain.pagination.Page;

/**
 * Contract of a repository that only reads: count, fetch, fetch a page and fetch by key.
 *
 * <p>
 * An entity that the application only reads (a report, a view of the database, a dashboard) implements this one and
 * has no writes to refuse. {@link Repository} extends it with the writes.
 * </p>
 *
 * @param <E> entity type
 * @param <C> search criteria type
 * @param <K> primary key type
 */
public interface ReadOnlyRepository<E, C, K> {

    int count(C criteria);

    List<E> fetch(C criteria, int offset, int limit);

    /** Fetches with no limit on the number of rows. */
    default List<E> fetch(C criteria) {
        return fetch(criteria, 0, 0);
    }

    /** Fetches with a limit and no offset (e.g. autocomplete, "top N"). */
    default List<E> fetch(C criteria, int limit) {
        return fetch(criteria, 0, limit);
    }

    /**
     * The slice {@code offset}/{@code limit} of the rows the criteria match, as {@link #fetch(Object, int, int)} gives
     * it, with how many rows match in all. Here, a count and a fetch; a repository over a database answers it in one
     * statement ({@code JsonQuery.fetchAndCount}).
     */
    default Counted<E> fetchAndCount(C criteria, int offset, int limit) {
        RowCap.checkSlice(offset, limit);
        var items = fetch(criteria, offset, limit);
        return new Counted<>(items, count(criteria));
    }

    /**
     * The page {@code page} (from 0) of {@code pageSize} rows, with the total ({@link #fetchAndCount}). A page whose
     * first row lies past what an offset can say — beyond any table this holds — is empty, with the real total, instead
     * of wrapping round to another page.
     */
    default Page<E> fetchPage(C criteria, int page, int pageSize) {
        RowCap.checkPage(page, pageSize);
        var offset = (long) page * pageSize;
        if (offset > Integer.MAX_VALUE) {
            return Page.of(List.of(), page, pageSize, count(criteria));
        }
        var counted = fetchAndCount(criteria, (int) offset, pageSize);
        return Page.of(counted.items(), page, pageSize, counted.totalItems());
    }

    /**
     * Fetches by key. Implemented in each entity's interface, as a {@code default} that builds the
     * {@code XxxCriteria} with equality on the key and delegates to {@code fetch}.
     *
     * @param projection {@code null} projects {@link #newProjection()}.
     * @return the entity, or {@code null} if there is no row with that key.
     */
    E fetchById(K id, E projection);

    E newProjection();
}
