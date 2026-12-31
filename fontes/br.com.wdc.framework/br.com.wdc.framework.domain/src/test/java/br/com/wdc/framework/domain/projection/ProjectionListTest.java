package br.com.wdc.framework.domain.projection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.List;
import java.util.Set;

import org.junit.Test;

import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.repository.RowCap;

/** A collection's projection: its one element, a slice within the cap, and a copy for each change. */
public class ProjectionListTest {

    @Test
    public void aList_holdsItsShape_andDoesNotChange() {
        var list = new ProjectionList<>("shape", "criteria");

        assertEquals(List.of("shape"), list);
        assertThrows(UnsupportedOperationException.class, () -> list.add("more"));
        assertThrows(UnsupportedOperationException.class, () -> list.remove(0));
        assertThrows(UnsupportedOperationException.class, list::clear);
    }

    @Test
    public void aSlice_isACopy() {
        var list = new ProjectionList<>("shape", "criteria");

        var sliced = list.withLimit(5)
                .withOffset(10);

        assertNull(list.getLimit());
        assertNull(list.getOffset());
        assertEquals(Integer.valueOf(5), sliced.getLimit());
        assertEquals(Integer.valueOf(10), sliced.getOffset());
        assertEquals("criteria", sliced.getCriteria());
        assertEquals(List.of("shape"), sliced);
    }

    @Test
    public void aLimitAboveTheCap_orANegativeSlice_isRefused() {
        new ProjectionList<>("shape", null, RowCap.MAX_ROWS, 0);
        assertThrows(InvalidRequestException.class, () -> new ProjectionList<>("shape", null, RowCap.MAX_ROWS + 1,
                null));
        assertThrows(InvalidRequestException.class, () -> new ProjectionList<>("shape", null, -1, null));
        assertThrows(InvalidRequestException.class, () -> new ProjectionList<>("shape", null, null, -1));
        assertThrows(InvalidRequestException.class, () -> new ProjectionSet<>("shape", null)
                .withLimit(RowCap.MAX_ROWS + 1));
    }

    @Test
    public void aSet_holdsItsShape_andDoesNotChange() {
        var set = new ProjectionSet<>("shape", "criteria");

        assertEquals(Set.of("shape"), set);
        assertThrows(UnsupportedOperationException.class, () -> set.add("more"));
        assertEquals(Integer.valueOf(3), set.withLimit(3)
                .getLimit());
    }
}
