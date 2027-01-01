package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.lang.Coded;
import br.com.wdc.framework.commons.lang.SortTerm;

/** A typed reader reads a name's value as its type; of a name given more than once, its first value. */
public class CubeIntentTest {

    enum Tab {
        DATA, MEDICAL_NOTES
    }

    enum Period implements Coded {
        DAYS7("7d"), DAYS30("30d");

        private final String code;

        Period(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    enum Sort {
        NAME, PET_COUNT, BALANCE
    }

    @Test
    public void anEnum_goesInTheAddressByItsCode_andWhatNoConstantHasIsTheDefault() {
        var intent = new CubeIntent();
        intent.setParameter("t", Tab.MEDICAL_NOTES);
        intent.setParameter("p", Period.DAYS7);
        assertEquals("medicalNotes", intent.getParameterAsString("t", null));
        assertEquals("7d", intent.getParameterAsString("p", null));
        var back = CubeIntent.parse(intent.toString());
        assertEquals(Tab.MEDICAL_NOTES, back.getParameterAsEnum("t", Tab.class, Tab.DATA));
        assertEquals(Period.DAYS7, back.getParameterAsEnum("p", Period.class, Period.DAYS30));
        for (var typed : List.of("MEDICAL_NOTES", "medical", "")) {
            assertEquals(typed, Tab.DATA, CubeIntent.parse("home?t=" + typed)
                    .getParameterAsEnum("t", Tab.class, Tab.DATA));
        }
        assertEquals(Tab.DATA, new CubeIntent().getParameterAsEnum("t", Tab.class, Tab.DATA));
        intent.setParameter("t", (Tab) null);
        assertEquals(null, intent.getParameterAsString("t", null));
    }

    @Test
    public void aDayAMomentAndATime_goInTheAddressAsIso_andATextThatIsNoneIsTheDefault() {
        var intent = new CubeIntent();
        intent.setParameter("d", LocalDate.of(2026, 12, 29));
        intent.setParameter("m", LocalDateTime.of(2026, 12, 29, 9, 30));
        intent.setParameter("t", LocalTime.of(9, 30));
        assertEquals("2026-12-29", intent.getParameterAsString("d", null));
        assertEquals("with its seconds", "2026-12-29T09:30:00", intent.getParameterAsString("m", null));
        assertEquals("09:30:00", intent.getParameterAsString("t", null));
        var back = CubeIntent.parse(intent.toString());
        assertEquals(LocalDate.of(2026, 12, 29), back.getParameterAsDate("d", null));
        assertEquals(LocalDateTime.of(2026, 12, 29, 9, 30), back.getParameterAsDateTime("m", null));
        assertEquals(LocalTime.of(9, 30), back.getParameterAsTime("t", null));
        var typed = CubeIntent.parse("home?d=2026-13-45&m=2026-12-29T09:30&t=25:00");
        var today = LocalDate.of(2026, 1, 15);
        assertEquals("no real day: the default", today, typed.getParameterAsDate("d", today));
        assertEquals("a moment without its seconds", LocalDateTime.of(2026, 12, 29, 9, 30), typed
                .getParameterAsDateTime("m", null));
        assertNull(typed.getParameterAsTime("t", null));
        intent.setParameter("d", (LocalDate) null);
        assertNull(intent.getParameterAsString("d", null));
    }

    @Test
    public void aListsPage_goesInTheAddressCountedFromOne_andTheFirstIsLeftOut() {
        var intent = new CubeIntent();
        intent.setPageParameter("p", 3);
        assertEquals("3", intent.getParameterAsString("p", null));
        assertEquals(3, CubeIntent.parse(intent.toString())
                .getParameterAsPage("p"));
        intent.setPageParameter("p", 1);
        assertEquals("the first page names none", null, intent.getParameterAsString("p", null));
        intent.setPageParameter("p", 0);
        assertEquals(null, intent.getParameterAsString("p", null));
        assertEquals(1, new CubeIntent().getParameterAsPage("p"));
        for (var typed : new String[] { "0", "-2", "+5", " 5", "5x", "x", "" }) {
            assertEquals(typed, 1, CubeIntent.parse("home?p=" + typed)
                    .getParameterAsPage("p"));
        }
        assertEquals("too large for a page: the largest, which the list brings to its last", Integer.MAX_VALUE,
                CubeIntent.parse("home?p=99999999999")
                        .getParameterAsPage("p"));
        assertEquals("past the last: the list keeps it within its pages", 9999, CubeIntent.parse("home?p=9999")
                .getParameterAsPage("p"));
    }

    @Test
    public void aListsOrder_goesInTheAddressByItsCodes_andWhatDoesNotReadIsDropped() {
        var intent = new CubeIntent();
        intent.setSortParameter("s", List.of(SortTerm.desc(Sort.PET_COUNT), SortTerm.asc(Sort.NAME)));
        assertEquals("petCount:desc,name", intent.getParameterAsString("s", null));
        var back = CubeIntent.parse(intent.toString());
        assertEquals(List.of(SortTerm.desc(Sort.PET_COUNT), SortTerm.asc(Sort.NAME)), back.getParameterAsSort("s",
                Sort.class, 3));
        var typed = CubeIntent.parse("home?s=age,balance:up,PET_COUNT,name:desc,name,balance,petCount");
        assertEquals("the unknown and a field again dropped, at most the count", List.of(SortTerm.desc(Sort.NAME),
                SortTerm.asc(Sort.BALANCE)), typed.getParameterAsSort("s", Sort.class, 2));
        assertEquals(List.of(), new CubeIntent().getParameterAsSort("s", Sort.class, 3));
        intent.setSortParameter("s", List.of());
        assertEquals(null, intent.getParameterAsString("s", null));
    }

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
    public void showScope_handsTheScopeToTheSlotOffered_andWithoutOne_failsNamingThePlaceThatAsked() {
        var root = CubePlace.root("root", app -> null);
        var middle = root.child("middle", app -> null);
        var deepest = middle.child("deepest", app -> null);
        var intent = new CubeIntent();
        intent.setPlace(deepest); // the navigation's target
        var shown = new Scope[1];
        intent.setScopeSlot("content", scope -> shown[0] = scope);
        var scope = new EmptyScope();

        intent.showScope("content", scope, middle);
        assertEquals(scope, shown[0]);

        var failure = org.junit.Assert.assertThrows(IllegalStateException.class,
                () -> intent.showScope("other", scope, middle));
        assertEquals("middle: no slot was offered by its parent", failure.getMessage());
    }
}
