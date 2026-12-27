package br.com.wdc.framework.domain.pagination;

import java.util.List;

/**
 * A slice of the rows a query matches, with how many it matches in all: what a list shows, and the total its pager
 * counts from.
 *
 * @param items      the rows of the slice
 * @param totalItems how many rows match, the slice aside
 */
public record Counted<T>(List<T> items, int totalItems) {

    public Counted {
        items = List.copyOf(items);
    }
}
