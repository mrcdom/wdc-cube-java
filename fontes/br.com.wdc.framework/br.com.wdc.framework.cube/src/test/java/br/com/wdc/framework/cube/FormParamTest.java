package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.commons.lang.SortTerm;

/**
 * A form value a remote client sends arrives as a double: one that is not the whole number the action takes — a
 * fraction, a number out of range — is the client's mistake, never a value cut to fit.
 */
public class FormParamTest {

    @Test
    public void aWholeNumber_isRead() {
        assertEquals(Long.valueOf(42), FormParam.asLong("p.id")
                .read(Map.of("p.id", 42.0), null));
        assertEquals(Integer.valueOf(3), FormParam.asInt("p.page")
                .read(Map.of("p.page", 3.0), null));
    }

    @Test
    public void aNumberThatIsNotTheWholeOneAsked_isTheClientsMistake() {
        for (Object value : new Object[] { 2.9, 1e30, Double.NaN }) {
            assertThrows(String.valueOf(value), ClientInputException.class, () -> FormParam.asLong("p.id")
                    .read(Map.of("p.id", value), null));
        }
        assertThrows(ClientInputException.class, () -> FormParam.asInt("p.page")
                .read(Map.of("p.page", 4294967297d), null));
    }

    @Test
    public void aDayAMomentAndATime_areRead_noneIsNull_andATextThatIsNoneIsTheClientsMistake() {
        assertEquals(LocalDate.of(2026, 12, 29), FormParam.asDate("day")
                .read(Map.of("day", "2026-12-29"), null));
        assertEquals(LocalDateTime.of(2026, 12, 29, 9, 30), FormParam.asDateTime("at")
                .read(Map.of("at", "2026-12-29T09:30"), null));
        assertEquals(LocalTime.of(9, 30), FormParam.asTime("opens")
                .read(Map.of("opens", "09:30:00"), null));
        for (Object wrong : new Object[] { "2026-13-45", "x", 20261229 }) {
            assertThrows(String.valueOf(wrong), ClientInputException.class, () -> FormParam.asDate("day")
                    .read(Map.of("day", wrong), null));
        }
        assertThrows(ClientInputException.class, () -> FormParam.asDateTime("at")
                .read(Map.of("at", "2026-12-29 09:30"), null));
        assertThrows(ClientInputException.class, () -> FormParam.asTime("opens")
                .read(Map.of("opens", "25:00"), null));
        assertNull(FormParam.asDate("day")
                .read(Map.of("day", ""), null));
        assertNull(FormParam.asDate("day")
                .read(Map.of(), null));
        var withNull = new HashMap<String, Object>();
        withNull.put("opens", null);
        assertNull(FormParam.asTime("opens")
                .read(withNull, null));
    }

    @Test
    public void anEnumIsReadByItsName_andAbsentOrEmptyIsNone() {
        var severity = FormParam.asEnum("p.severity", AlertSeverity.class);
        assertEquals(AlertSeverity.WARNING, severity.read(Map.of("p.severity", "WARNING"), null));
        assertNull(severity.read(Map.of(), null));
        assertNull(severity.read(Map.of("p.severity", ""), null));
        var withNull = new HashMap<String, Object>();
        withNull.put("p.severity", null);
        assertNull(severity.read(withNull, null));
    }

    enum Sort {
        NAME, BALANCE
    }

    @Test
    public void aListsOrder_isReadByItsTermsNames_andAbsentOrEmptyIsNone() {
        var sort = FormParam.asSort("p.sort", Sort.class);
        assertEquals(List.of(SortTerm.desc(Sort.BALANCE), SortTerm.asc(Sort.NAME)), sort.read(Map.of("p.sort",
                "BALANCE:desc,NAME"), null));
        assertEquals(List.of(), sort.read(Map.of(), null));
        assertEquals(List.of(), sort.read(Map.of("p.sort", ""), null));
        for (Object value : new Object[] { "AGE", "name", "NAME:up", "NAME,", "NAME,,BALANCE" }) {
            assertThrows(String.valueOf(value), ClientInputException.class, () -> sort.read(Map.of("p.sort", value),
                    null));
        }
        assertEquals("an event's terms may have spaces around them", List.of(SortTerm.asc(Sort.NAME), SortTerm.desc(
                Sort.BALANCE)), sort.read(Map.of("p.sort", " NAME , BALANCE:desc"), null));
        var tooMany = String.join(",", java.util.Collections.nCopies(FormParam.MAX_SORT_TERMS + 1, "NAME"));
        assertThrows(ClientInputException.class, () -> sort.read(Map.of("p.sort", tooMany), null));
    }

    @Test
    public void aNameTheEnumDoesNotHave_isTheClientsMistake() {
        var severity = FormParam.asEnum("p.severity", AlertSeverity.class);
        for (Object value : new Object[] { "warning", "LOUD", " WARNING" }) {
            assertThrows(String.valueOf(value), ClientInputException.class,
                    () -> severity.read(Map.of("p.severity", value), null));
        }
    }

    @Test
    public void aFailureToConvert_repeatsAtMostFortyCharactersOfTheClientsText() {
        var day = FormParam.asDate("day");
        var failure = assertThrows(ClientInputException.class, () -> day.read(Map.of("day", "x".repeat(500)), null));
        assertEquals("form value 'day' does not convert: '" + "x".repeat(40) + "…' is no day", failure.getMessage());
        var shortOne = assertThrows(ClientInputException.class, () -> day.read(Map.of("day", "tomorrow"), null));
        assertEquals("form value 'day' does not convert: 'tomorrow' is no day", shortOne.getMessage());

        for (var whole : java.util.List.of(FormParam.asInt("n"), FormParam.asLong("n"))) {
            var number = assertThrows(ClientInputException.class, () -> whole.read(Map.of("n", "9".repeat(500)), null));
            assertEquals("form value 'n' does not convert: '" + "9".repeat(40) + "…' is no whole number",
                    number.getMessage());
            for (Throwable t = number; t != null; t = t.getCause()) {
                assertFalse("the client's text goes no further whole", String.valueOf(t.getMessage())
                        .contains("9".repeat(41)));
            }
            var text = assertThrows(ClientInputException.class, () -> whole.read(Map.of("n", "ten"), null));
            assertEquals("form value 'n' does not convert: 'ten' is no whole number", text.getMessage());
        }
        assertEquals(Integer.valueOf(7), FormParam.asInt("n")
                .read(Map.of("n", "7"), null));
        assertEquals(null, FormParam.asLong("n")
                .read(Map.of("n", ""), null));
    }

    @Test
    public void aDecoderThatThrowsIllegalState_isTheClientsMistake_butDecipheringIsTheServers() {
        var odd = FormParam.<Integer> of("p.size", value -> {
            throw new IllegalStateException("not a size");
        });
        assertThrows(ClientInputException.class, () -> odd.read(Map.of("p.size", "x"), null));
        var unsupported = FormParam.<Integer> of("p.size", value -> {
            throw new UnsupportedOperationException("no sizes");
        });
        assertThrows(ClientInputException.class, () -> unsupported.read(Map.of("p.size", "x"), null));

        assertThrows("a ciphered value read with no application", IllegalStateException.class,
                () -> FormParam.ciphered("p.password")
                        .read(Map.of("p.password", "c2VjcmV0"), null));
    }

    @Test
    public void aCipheredValueSentBeforeTheKey_isTheClientsMistake() {
        var app = new KeylessApp();
        assertThrows(ClientInputException.class, () -> FormParam.ciphered("p.password")
                .read(Map.of("p.password", "c2VjcmV0"), app));
    }

    @Test
    public void aCipheredValueInAnApplicationWithNoRemoteClient_isTheServersMistake() {
        var app = new LocalApp();
        assertThrows(UnsupportedOperationException.class, () -> FormParam.ciphered("p.password")
                .read(Map.of("p.password", "c2VjcmV0"), app));
    }

    /** The remote host before its connection agreed a key. */
    private static final class KeylessApp extends LocalApp {

        @Override
        public String decipherClientValue(String b64Text) {
            throw new IllegalStateException("no key agreed");
        }
    }

    /** An application with no remote client: it deciphers nothing. */
    private static class LocalApp extends CubePlaceTest.TestApp {
    }
}
