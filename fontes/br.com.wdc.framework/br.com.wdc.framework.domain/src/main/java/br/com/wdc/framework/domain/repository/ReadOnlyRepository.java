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
     * The page {@code page} (from 0) of {@code pageSize} rows, with the total ({@link #fetchAndCount}): one query when
     * the page is there. Past the last page it answers the last one, and with no row at all the first, empty —
     * {@link Page#page()} says which page it is: an address kept from before, or rows gone since, still show a page.
     * Only then is it asked again, from the total.
     */
    default Page<E> fetchPage(C criteria, int page, int pageSize) {
        RowCap.checkPage(page, pageSize);
        var offset = (long) page * pageSize;
        var counted = offset > Integer.MAX_VALUE
                ? new Counted<E>(List.of(), count(criteria))
                : fetchAndCount(criteria, (int) offset, pageSize);
        if (!counted.items().isEmpty() || page == 0) {
            return Page.of(counted.items(), page, pageSize, counted.totalItems());
        }
        if (counted.totalItems() == 0) {
            return Page.of(List.of(), 0, pageSize, 0);
        }
        // past the last page: the last one, as the total says; rows gone meanwhile leave it as it comes
        var last = (counted.totalItems() - 1) / pageSize;
        var lastPage = fetchAndCount(criteria, last * pageSize, pageSize);
        return Page.of(lastPage.items(), last, pageSize, lastPage.totalItems());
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
