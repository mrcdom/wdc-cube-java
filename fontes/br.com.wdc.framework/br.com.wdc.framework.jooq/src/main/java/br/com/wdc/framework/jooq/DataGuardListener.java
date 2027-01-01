package br.com.wdc.framework.jooq;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.util.List;

import org.jooq.DataType;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.Field;
import org.jooq.Param;
import org.jooq.Query;

import br.com.wdc.framework.domain.exception.ConstraintViolationException;
import br.com.wdc.framework.domain.exception.InvalidRequestException;

/**
 * What every statement of a repository goes through, whoever calls it — a presenter in the server or the REST API:
 *
 * <ul>
 * <li>a value no column can hold is refused before the statement runs ({@link InvalidRequestException}): text with half
 * of a surrogate pair, which a database may store and then fail to read back (every listing of the table would fail
 * with it), a NaN or infinite number, and a day or a moment outside the years 1 to 9999, which a reader of the row
 * could not parse back;</li>
 * <li>a moment or a time of day is cut at the microsecond before the statement is written, the most any column keeps
 * and any parameter carries: the database would round it, {@code 9999-12-31T23:59:59.9999999} into the year 10000 and
 * {@code 23:59:59.9999999} into {@code 24:00:00} (the values of a batch are checked, not cut). A value written is cut
 * further, at the digits its column declares, by what writes it: {@link ChangedColumns}, and a statement written by
 * hand through {@link #cut(Object, Field)}; a value compared is not, since the database compares it whole
 * ({@code at >= 10:00:00.5} over a {@code TIMESTAMP(0)} must not find {@code 10:00:00});</li>
 * <li>a change the data refuses (SQLState class 23: a reference to a row that does not exist, a required field without
 * a value, a value already taken) becomes a {@link ConstraintViolationException}: the request is wrong, not the
 * server;</li>
 * <li>a value the column cannot hold as it is (SQLState 22001: a text longer than the column; 22003: a number out of
 * its range; 22021: a character the database does not store in text, PostgreSQL's NUL) becomes an
 * {@link InvalidRequestException}, for the same reason.</li>
 * </ul>
 */
public class DataGuardListener implements ExecuteListener {

    private static final long serialVersionUID = 1L;

    @Override
    public void renderStart(ExecuteContext ctx) {
        var query = ctx.query();
        if (query == null) {
            return;
        }
        var params = query.getParams()
                .values()
                .toArray(new Param<?>[0]);
        for (int i = 0; i < params.length; i++) {
            var value = params[i].getValue();
            var cut = cut(value);
            if (cut != value) {
                query.bind(i + 1, cut);
            }
        }
    }

    /** The microsecond: what a moment's column keeps at most, and what one that declares nothing is cut at. */
    static final int MICROSECOND_DIGITS = 6;

    /** The fractional digits of a second that {@code type} keeps: those it declares, at most six; else six. */
    static int digitsOf(DataType<?> type) {
        if (type == null || !type.precisionDefined()) {
            return MICROSECOND_DIGITS;
        }
        return Math.clamp(type.precision(), 0, MICROSECOND_DIGITS);
    }

    /**
     * {@code value} as {@code column} keeps it: a moment or a time of day cut at the fractional digits of a second the
     * column's type declares ({@code TIMESTAMP(0)}: the second; {@code TIME(3)}: the millisecond), never rounded, so
     * the database does not round {@code 2026-12-30T23:59:59.7} into the next day; any other value as it is. What
     * writes a value by hand ({@code insertInto(...).set(column, cut(value, column))}) cuts it here; a condition never
     * does.
     */
    @SuppressWarnings("unchecked")
    public static <T> T cut(T value, Field<T> column) {
        return (T) cut(value, digitsOf(column.getDataType()));
    }

    /** A moment or a time of day cut at the microsecond; any other value as it is. */
    static Object cut(Object value) {
        return cut(value, MICROSECOND_DIGITS);
    }

    /**
     * A moment or a time of day cut at {@code digits} fractional digits of a second (0 to 6), never rounded; any other
     * value as it is.
     */
    static Object cut(Object value, int digits) {
        var step = STEP_NANOS[digits];
        return switch (value) {
            case LocalDateTime t -> t.minusNanos(t.getNano() % step);
            case OffsetDateTime t -> t.minusNanos(t.getNano() % step);
            case Instant t -> t.minusNanos(t.getNano() % step);
            case LocalTime t -> t.minusNanos(t.getNano() % step);
            case OffsetTime t -> t.minusNanos(t.getNano() % step);
            case null, default -> value;
        };
    }

    /** The nanoseconds of the last fractional digit kept, by the digits kept. */
    private static final int[] STEP_NANOS = { 1_000_000_000, 100_000_000, 10_000_000, 1_000_000, 100_000, 10_000,
            1_000 };

    @Override
    public void executeStart(ExecuteContext ctx) {
        check(ctx.query());
        var batch = ctx.batchQueries();
        if (batch != null) {
            for (var query : batch) {
                check(query);
            }
        }
    }

    private static void check(Query query) {
        if (query == null) {
            return;
        }
        check(query.getBindValues());
    }

    static void check(List<Object> values) {
        for (var value : values) {
            if (value instanceof String text && !wellFormed(text)) {
                throw new InvalidRequestException("Text with half of a surrogate pair is no Unicode text");
            }
            if (value instanceof Double d && !Double.isFinite(d) || value instanceof Float f && !Float.isFinite(f)) {
                throw new InvalidRequestException("A number must be finite: " + value);
            }
            var year = yearOf(value);
            if (year != null && (year < 1 || year > 9999)) {
                throw new InvalidRequestException("A date is out of the years 1 to 9999: " + value);
            }
        }
    }

    private static final Instant FIRST = LocalDate.of(1, 1, 1)
            .atStartOfDay()
            .toInstant(ZoneOffset.UTC);

    private static final Instant PAST_LAST = LocalDate.of(10_000, 1, 1)
            .atStartOfDay()
            .toInstant(ZoneOffset.UTC);

    private static Integer yearOf(Object value) {
        return switch (value) {
            case LocalDate d -> d.getYear();
            case LocalDateTime t -> t.getYear();
            case OffsetDateTime t -> t.getYear();
            case Instant t -> t.isBefore(FIRST) ? 0 : t.isBefore(PAST_LAST) ? 1 : 10_000;
            case null, default -> null;
        };
    }

    static boolean wellFormed(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c) && i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
                i++;
            } else if (Character.isSurrogate(c)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void exception(ExecuteContext ctx) {
        var sql = ctx.sqlException();
        var state = sql == null ? null : sql.getSQLState();
        if (state == null) {
            return;
        }
        var unfit = switch (state) {
            case "22001" -> "A text is longer than its field holds";
            case "22003" -> "A number is out of the range its field holds";
            case "22021" -> "A text has a character the database does not store";
            case "22025" -> "A search pattern ends with an escape that escapes nothing";
            default -> null;
        };
        if (unfit != null) {
            ctx.exception(new InvalidRequestException(unfit));
            return;
        }
        if (!state.startsWith("23")) {
            return;
        }
        ctx.exception(new ConstraintViolationException(switch (state) {
            case "23502" -> "A required field has no value";
            case "23503", "23506" -> "A reference to a row that does not exist, or a row that is still referenced";
            case "23505" -> "A value that is already taken";
            default -> "The data refuses the change";
        }));
    }
}
