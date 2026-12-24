package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** A typed reader of a name given more than once reads its first value. */
public class CubeIntentTest {

    @Test
    public void aRepeatedName_isReadByItsFirstValue() {
        var intent = CubeIntent.parse("home?a=1&a=2&s=x&s=y");

        assertEquals(Long.valueOf(1), intent.getParameterAsLong("a", null));
        assertEquals(Integer.valueOf(1), intent.getParameterAsInteger("a", null));
        assertEquals(Double.valueOf(1), intent.getParameterAsDouble("a", null));
        assertEquals("x", intent.getParameterAsString("s", null));
    }

    @Test
    public void aRepeatedNameSetAsAnArray_isReadByItsFirstValue() {
        var intent = new CubeIntent();
        intent.setParameter("s", new String[] { "x", "y" });
        intent.setParameter("n", new String[] { "7", "8" });

        assertEquals("x", intent.getParameterAsString("s", null));
        assertEquals(Long.valueOf(7), intent.getParameterAsLong("n", null));
    }

    @Test
    public void anEmptyArray_readsTheDefault() {
        var intent = new CubeIntent();
        intent.setParameter("s", new String[0]);

        assertEquals("d", intent.getParameterAsString("s", "d"));
        assertEquals(Long.valueOf(9), intent.getParameterAsLong("s", 9L));
    }
}
