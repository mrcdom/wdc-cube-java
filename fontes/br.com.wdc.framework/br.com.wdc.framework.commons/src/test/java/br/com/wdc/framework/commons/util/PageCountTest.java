package br.com.wdc.framework.commons.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class PageCountTest {

    @Test
    public void thePagesOfATotal_atLeastOne() {
        assertEquals(1, new PageCount(0, 25).pages());
        assertEquals(1, new PageCount(25, 25).pages());
        assertEquals(2, new PageCount(26, 25).pages());
        assertEquals(4, new PageCount(100, 25).pages());
        assertEquals("a total no int counts", Integer.MAX_VALUE, new PageCount(Long.MAX_VALUE, 1).pages());
    }

    @Test
    public void aTotalNearTheLargest_doesNotWrap() {
        assertEquals(Integer.MAX_VALUE, new PageCount(Long.MAX_VALUE, 10).pages());
        assertEquals(Integer.MAX_VALUE, new PageCount(Long.MAX_VALUE - 1, Integer.MAX_VALUE).pages());
        assertEquals(Integer.MAX_VALUE, new PageCount(Long.MAX_VALUE, 1).clamp(Integer.MAX_VALUE));
    }

    @Test
    public void aPageAsked_isKeptWithinThem() {
        var count = new PageCount(60, 25);
        assertEquals(1, count.clamp(0));
        assertEquals(1, count.clamp(-3));
        assertEquals(2, count.clamp(2));
        assertEquals(3, count.clamp(9999));
        assertEquals("an empty list has its one page", 1, new PageCount(0, 25).clamp(4));
    }

    @Test
    public void aPageStartsAtItsOffset() {
        var count = new PageCount(60, 25);
        assertEquals(0, count.offsetOf(1));
        assertEquals(50, count.offsetOf(3));
        assertThrows(IllegalArgumentException.class, () -> count.offsetOf(0));
    }

    @Test
    public void aTotalOrSizeThatIsNone_isRefused() {
        assertThrows(IllegalArgumentException.class, () -> new PageCount(-1, 25));
        assertThrows(IllegalArgumentException.class, () -> new PageCount(10, 0));
    }
}
