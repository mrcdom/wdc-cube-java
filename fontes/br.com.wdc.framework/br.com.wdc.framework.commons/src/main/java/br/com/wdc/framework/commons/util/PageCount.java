package br.com.wdc.framework.commons.util;

/**
 * The pages of a list: {@code total} rows, {@code size} a page, counted from 1 as a person counts. What a presenter
 * keeps a page asked for within ({@link #clamp}), and slices its query with ({@link #offsetOf}).
 *
 * <pre>
 * var count = new PageCount(total, PAGE_SIZE);
 * this.scope.pages.set(count.pages());
 * this.page = count.clamp(asked);          // 0, -3 or 9999 → a page that exists
 * </pre>
 *
 * @param total how many rows the list has, 0 or more
 * @param size  how many rows a page shows, 1 or more
 */
public record PageCount(long total, int size) {

    public PageCount {
        if (total < 0) {
            throw new IllegalArgumentException("total must be 0 or more: " + total);
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be 1 or more: " + size);
        }
    }

    /** How many pages there are: at least one, the empty list's. */
    public int pages() {
        // no total + size - 1: near Long.MAX_VALUE it would wrap
        var pages = total / size + (total % size > 0 ? 1 : 0);
        return (int) Math.max(1, Math.min(pages, Integer.MAX_VALUE));
    }

    /** {@code page} kept within the pages: 1 for one before the first, the last for one past it. */
    public int clamp(int page) {
        return Math.max(1, Math.min(page, pages()));
    }

    /** The row {@code page} starts at, counted from 0: the offset of its query's slice. */
    public long offsetOf(int page) {
        if (page < 1) {
            throw new IllegalArgumentException("a page is 1 or more: " + page);
        }
        return (long) (page - 1) * size;
    }
}
