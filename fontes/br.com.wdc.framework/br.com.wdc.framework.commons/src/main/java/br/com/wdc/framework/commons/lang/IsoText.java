package br.com.wdc.framework.commons.lang;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * A day, a moment and a time as the presentation writes them in an address, a form and a scope: ISO 8601, one text
 * for one value, so two texts of the same moment are equal. The seconds are always written, a fraction only when it is
 * not zero, with no trailing zero:
 * <ul>
 * <li>a day: {@code 2026-12-29};</li>
 * <li>a moment of a day: {@code 2026-12-29T09:30:00}, {@code 2026-12-29T09:30:00.5};</li>
 * <li>a time of day: {@code 09:30:00};</li>
 * <li>a moment with its offset: {@code 2026-12-29T09:30:00-03:00}, {@code 2026-12-29T12:30:00Z}.</li>
 * </ul>
 * A text read may leave the seconds out ({@code 2026-12-29T09:30}, {@code 09:30}); one that is no real day or time
 * ({@code 2026-13-45}, {@code 25:00}) reads as {@code null}.
 */
public final class IsoText {

    private IsoText() {
    }

    /** {@code 2026-12-29}; {@code null} for {@code null}. */
    public static String of(LocalDate day) {
        return day == null ? null : DateTimeFormatter.ISO_LOCAL_DATE.format(day);
    }

    /** {@code 2026-12-29T09:30:00}; {@code null} for {@code null}. */
    public static String of(LocalDateTime moment) {
        return moment == null ? null : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(moment);
    }

    /** {@code 09:30:00}; {@code null} for {@code null}. */
    public static String of(LocalTime time) {
        return time == null ? null : DateTimeFormatter.ISO_LOCAL_TIME.format(time);
    }

    /** {@code 2026-12-29T09:30:00-03:00}; {@code null} for {@code null}. */
    public static String of(OffsetDateTime moment) {
        return moment == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(moment);
    }

    /** The day the text names; {@code null} for none, {@code ""} or a text that is no real day. */
    public static LocalDate date(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** The moment the text names, its seconds optional; {@code null} for none, {@code ""} or one that is no moment. */
    public static LocalDateTime dateTime(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** The time the text names, its seconds optional; {@code null} for none, {@code ""} or one that is no time. */
    public static LocalTime time(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return LocalTime.parse(text, DateTimeFormatter.ISO_LOCAL_TIME);
        } catch (DateTimeException e) {
            return null;
        }
    }
}
