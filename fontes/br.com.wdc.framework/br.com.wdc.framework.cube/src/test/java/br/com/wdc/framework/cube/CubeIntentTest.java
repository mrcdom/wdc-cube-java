package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.Test;

/** A typed reader reads a name's value as its type; of a name given more than once, its first value. */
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

    @Test
    public void aCharacter_aBigInteger_andABigDecimal_areReadAsTheirTypes_byTheirFirstValue() {
        var intent = CubeIntent.parse("home?c=xy&c=z&i=123456789012345678901234567890&i=1&d=1.50&d=2");

        assertEquals(Character.valueOf('x'), intent.getParameterAsCharacter("c", null));
        assertEquals(new BigInteger("123456789012345678901234567890"), intent.getParameterAsBigInteger("i", null));
        assertEquals(new BigDecimal("1.50"), intent.getParameterAsBigDecimal("d", null));
    }

    @Test
    public void aValueThatIsNotANumber_readsTheDefault() {
        var intent = CubeIntent.parse("home?i=x&d=y&c=");

        assertEquals(BigInteger.TEN, intent.getParameterAsBigInteger("i", BigInteger.TEN));
        assertEquals(BigDecimal.ONE, intent.getParameterAsBigDecimal("d", BigDecimal.ONE));
        assertEquals(Character.valueOf('d'), intent.getParameterAsCharacter("c", 'd'));
    }

    @Test
    public void aSlotSetToNull_isTakenAway_andACopyCarriesNoEntryForIt() throws Exception {
        var intent = new CubeIntent();
        ScopeSlot slot = scope -> {
        };
        intent.setScopeSlot("content", slot);
        intent.setScopeSlot("content", null);

        assertEquals(null, intent.getScopeSlot("content"));
        var attributes = CubeIntent.class.getDeclaredField("attributes");
        attributes.setAccessible(true);
        var held = (java.util.Map<?, ?>) attributes.get(intent.copy());
        assertEquals("no entry is left for the name", false, held != null && held.containsKey("content"));
    }

    @Test
    public void showScope_handsTheScopeToTheSlotOffered_andWithoutOne_failsNamingThePlace() {
        var intent = new CubeIntent();
        var shown = new Scope[1];
        intent.setScopeSlot("content", scope -> shown[0] = scope);
        var scope = new EmptyScope();

        intent.showScope("content", scope);
        assertEquals(scope, shown[0]);

        var failure = org.junit.Assert.assertThrows(IllegalStateException.class,
                () -> intent.showScope("other", scope));
        assertEquals(true, failure.getMessage().endsWith(": no slot was offered by its parent"));
    }
}
