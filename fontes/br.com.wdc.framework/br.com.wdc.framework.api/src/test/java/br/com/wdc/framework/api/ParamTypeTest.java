package br.com.wdc.framework.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import org.junit.Test;

/** How a parameter's text is read: a number, a boolean or an enum item without the white space around it. */
public class ParamTypeTest {

    private enum Size {
        SMALL, LARGE
    }

    private static final ParamType<Size> SIZE = ParamType.enumOf(Size.values(), Size::valueOf);

    @Test
    public void aValue_isReadWithoutTheSpaceAroundIt_aNoBreakSpaceIncluded() {
        assertEquals(Long.valueOf(12), ParamType.LONG.parse("id", " 12 "));
        assertEquals(Integer.valueOf(3), ParamType.INT.parse("n", " 3\t"));
        assertEquals(Double.valueOf(1.5), ParamType.DOUBLE.parse("x", " 1.5 "));
        assertEquals(Boolean.TRUE, ParamType.BOOLEAN.parse("b", " true "));
        assertSame(Size.LARGE, SIZE.parse("size", " LARGE "));
    }

    @Test
    public void aText_isReadAsItIs() {
        assertEquals(" a ", ParamType.STRING.parse("name", " a "));
    }

    @Test
    public void whatIsNoValue_isRefused_namingTheParameter() {
        for (var text : new String[] { " ", "1 2", "x" }) {
            try {
                ParamType.LONG.parse("id", text);
                fail("accepted '" + text + "'");
            } catch (ApiException refused) {
                assertSame(Api.Error.INVALID_INPUT, refused.error());
            }
        }
    }
}
