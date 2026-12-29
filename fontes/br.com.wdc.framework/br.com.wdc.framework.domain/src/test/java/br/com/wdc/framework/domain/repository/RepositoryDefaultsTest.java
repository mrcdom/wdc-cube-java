package br.com.wdc.framework.domain.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** What every repository gets from its interfaces: paging, and the fields an update writes. */
public class RepositoryDefaultsTest {

    /** A repository of {@code rows} rows that records the offsets it is asked for. */
    private static final class Rows implements ReadOnlyRepository<String, Object, Long> {

        final int rows;
        final List<Integer> offsets = new ArrayList<>();

        Rows(int rows) {
            this.rows = rows;
        }

        @Override
        public int count(Object criteria) {
            return rows;
        }

        @Override
        public List<String> fetch(Object criteria, int offset, int limit) {
            offsets.add(offset);
            var slice = new ArrayList<String>();
            for (var row = offset; row < rows && slice.size() < limit; row++) {
                slice.add("row " + row);
            }
            return slice;
        }

        @Override
        public String fetchById(Long id, String projection) {
            return null;
        }

        @Override
        public String newProjection() {
            return "";
        }
    }

    /** A page that is there is asked once. */
    @Test
    public void aPageThatIsThere_isAskedOnce() {
        var repo = new Rows(25);

        var page = repo.fetchPage(null, 1, 10);

        assertEquals(List.of(10), repo.offsets);
        assertEquals(1, page.page());
        assertEquals(10, page.items().size());
        assertEquals(3, page.totalPages());
        assertEquals(25, page.totalItems());
    }

    /** Past the last page, the last one: the page answered says which. */
    @Test
    public void aPagePastTheLast_isTheLast() {
        var repo = new Rows(25);

        var page = repo.fetchPage(null, 7, 10);

        assertEquals(List.of(70, 20), repo.offsets);
        assertEquals(2, page.page());
        assertEquals(List.of("row 20", "row 21", "row 22", "row 23", "row 24"), page.items());
        assertEquals(25, page.totalItems());
    }

    /** A last page that is full is the last one too, not the one after it. */
    @Test
    public void aPagePastAFullLastPage_isThatPage() {
        var repo = new Rows(20);

        var page = repo.fetchPage(null, 5, 10);

        assertEquals(1, page.page());
        assertEquals(10, page.items().size());
    }

    /** With no row at all, any page is the first, empty, asked no further. */
    @Test
    public void anyPageOfNoRows_isTheFirst() {
        var repo = new Rows(0);

        var page = repo.fetchPage(null, 3, 10);

        assertEquals(List.of(30), repo.offsets);
        assertEquals(0, page.page());
        assertEquals(List.of(), page.items());
        assertEquals(0, page.totalPages());
    }

    /** A page whose first row lies past what an offset can say is the last one too — never a wrapped offset. */
    @Test
    public void aPageBeyondAnyOffset_isTheLast() {
        var repo = new Rows(10);

        var page = repo.fetchPage(null, 4_294_968, RowCap.MAX_ROWS); // 4,294,968 × 1000 wraps to 704 in an int

        assertEquals(0, page.page());
        assertEquals(10, page.items().size());
        assertEquals(10, page.totalItems());
        assertEquals("never asked with a wrapped offset", List.of(0), repo.offsets);
    }

    /** A binary field is compared by content: the same image read again is no change. */
    @Test
    public void aBinaryFieldWithTheSameBytes_isNoChange() {
        record Row(byte[] image) {
        }
        var projection = new Row(new byte[0]);

        assertFalse(Repository.changed(new Row(new byte[] { 1, 2 }), new Row(new byte[] { 1, 2 }), projection,
                Row::image));
        assertTrue(Repository.changed(new Row(new byte[] { 1, 2 }), new Row(new byte[] { 1, 3 }), projection,
                Row::image));
    }
}
