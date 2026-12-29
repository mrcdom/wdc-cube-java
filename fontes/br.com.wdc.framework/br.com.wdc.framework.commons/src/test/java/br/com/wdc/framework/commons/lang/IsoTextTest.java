package br.com.wdc.framework.commons.lang;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.Test;

public class IsoTextTest {

    @Test
    public void aValue_isOneText_withItsSeconds() {
        assertEquals("2026-12-29", IsoText.of(LocalDate.of(2026, 12, 29)));
        assertEquals("2026-12-29T09:30:00", IsoText.of(LocalDateTime.of(2026, 12, 29, 9, 30)));
        assertEquals("2026-12-29T09:30:00.5", IsoText.of(LocalDateTime.of(2026, 12, 29, 9, 30, 0, 500_000_000)));
        assertEquals("09:30:00", IsoText.of(LocalTime.of(9, 30)));
        assertEquals("2026-12-29T09:30:00-03:00", IsoText.of(OffsetDateTime.of(2026, 12, 29, 9, 30, 0, 0,
                ZoneOffset.ofHours(-3))));
        assertNull(IsoText.of((LocalDate) null));
    }

    @Test
    public void aText_readsWithOrWithoutItsSeconds() {
        assertEquals(LocalDate.of(2026, 12, 29), IsoText.date("2026-12-29"));
        assertEquals(LocalDateTime.of(2026, 12, 29, 9, 30), IsoText.dateTime("2026-12-29T09:30"));
        assertEquals(LocalDateTime.of(2026, 12, 29, 9, 30), IsoText.dateTime("2026-12-29T09:30:00"));
        assertEquals(LocalTime.of(9, 30), IsoText.time("09:30"));
        assertEquals("one text for one moment", IsoText.of(IsoText.dateTime("2026-12-29T09:30")), IsoText.of(IsoText
                .dateTime("2026-12-29T09:30:00")));
    }

    @Test
    public void aTextThatIsNoRealValue_readsAsNull() {
        for (var text : new String[] { null, "", "2026-13-45", "2026-02-30", "29/12/2026", "x" }) {
            assertNull(text, IsoText.date(text));
        }
        assertNull(IsoText.dateTime("2026-12-29"));
        assertNull(IsoText.dateTime("2026-12-29T25:00"));
        assertNull(IsoText.time("9:30"));
        assertNull(IsoText.time("24:00"));
    }
}
