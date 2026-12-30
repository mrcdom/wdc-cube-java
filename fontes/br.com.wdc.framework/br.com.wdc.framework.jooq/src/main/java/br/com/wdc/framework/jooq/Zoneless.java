package br.com.wdc.framework.jooq;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.jooq.Binding;
import org.jooq.BindingGetResultSetContext;
import org.jooq.BindingGetSQLInputContext;
import org.jooq.BindingGetStatementContext;
import org.jooq.BindingRegisterContext;
import org.jooq.BindingSQLContext;
import org.jooq.BindingSetSQLOutputContext;
import org.jooq.BindingSetStatementContext;
import org.jooq.Converter;
import org.jooq.DataType;
import org.jooq.Field;
import org.jooq.RenderContext;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

/**
 * A day ({@link LocalDate}, a {@code DATE}) and a wall-clock time ({@link LocalDateTime}, a {@code TIMESTAMP} without
 * time zone) bound to a statement and read from it as they are.
 *
 * <p>
 * jOOQ binds them as a {@code java.sql.Date} and a {@code java.sql.Timestamp}, which pass through the JVM's default zone
 * and its calendar: a time in that zone's daylight-saving gap ({@code 2026-03-29T02:30} in Berlin) does not exist there,
 * and is written and compared as an hour later; a day before 1582 is counted in the Julian calendar, so
 * {@code 0001-01-01} comes back as {@code 0000-12-29}. These types bind with {@code setObject} and read with
 * {@code getObject} of the {@code java.time} class, which take no zone, on H2 and on PostgreSQL alike.
 * </p>
 *
 * <p>
 * {@code GenerateJooqSchema} gives every {@code DATE} and {@code TIMESTAMP} column these types, so whatever uses a
 * generated column binds through them: an insert, an update, {@link ChangedColumns}, a criterion, a condition written by
 * hand. {@link CriterionTranslator} and an aggregate take a column made another way through {@link #of}; a value with
 * no column ({@code DSL.val(at)}) binds through jOOQ's own unless it is made with {@link #value}.
 * </p>
 */
public final class Zoneless {

    /** {@code DATE}, bound and read as a {@link LocalDate}. */
    public static final DataType<LocalDate> DAY = SQLDataType.LOCALDATE.asConvertedDataType(new DayBinding());

    /** {@code TIMESTAMP(6)}, bound and read as a {@link LocalDateTime}. */
    public static final DataType<LocalDateTime> WALL_CLOCK = SQLDataType.LOCALDATETIME(6)
            .asConvertedDataType(new WallClockBinding());

    private Zoneless() {
    }

    /** {@code day} as a bind value of {@link #DAY}. */
    public static Field<LocalDate> value(LocalDate day) {
        return DSL.val(day, DAY);
    }

    /** {@code dateTime} as a bind value of {@link #WALL_CLOCK}. */
    public static Field<LocalDateTime> value(LocalDateTime dateTime) {
        return DSL.val(dateTime, WALL_CLOCK);
    }

    /**
     * The field bound through these types when it holds a day or a wall-clock time and is not bound through them
     * already; any other field as it is.
     */
    @SuppressWarnings("unchecked")
    public static <T> Field<T> of(Field<T> field) {
        var binding = field.getBinding();
        if (binding instanceof Direct<?>) {
            return field;
        }
        if (field.getType() == LocalDateTime.class) {
            return (Field<T>) ((Field<LocalDateTime>) field).coerce(WALL_CLOCK);
        }
        if (field.getType() == LocalDate.class) {
            return (Field<T>) ((Field<LocalDate>) field).coerce(DAY);
        }
        return field;
    }

    /** The binding of a {@code TIMESTAMP} without time zone; {@code GenerateJooqSchema} names it. */
    public static final class WallClockBinding extends Direct<LocalDateTime> {

        private static final long serialVersionUID = 1L;

        public WallClockBinding() {
            super(LocalDateTime.class, Types.TIMESTAMP, "timestamp", "timestamp(6)");
        }

        @Override
        String literal(LocalDateTime value) {
            return value.toString()
                    .replace('T', ' ');
        }
    }

    /** The binding of a {@code DATE}; {@code GenerateJooqSchema} names it. */
    public static final class DayBinding extends Direct<LocalDate> {

        private static final long serialVersionUID = 1L;

        public DayBinding() {
            super(LocalDate.class, Types.DATE, "date", "date");
        }

        @Override
        String literal(LocalDate value) {
            return value.toString();
        }
    }

    /** A value bound and read by its own class, with no conversion. */
    abstract static class Direct<T> implements Binding<T, T> {

        private static final long serialVersionUID = 1L;

        private final Class<T> type;
        private final int sqlType;
        private final String keyword;
        private final String typeName;
        private final Converter<T, T> identity;

        Direct(Class<T> type, int sqlType, String keyword, String typeName) {
            this.type = type;
            this.sqlType = sqlType;
            this.keyword = keyword;
            this.typeName = typeName;
            this.identity = Converter.ofNullable(type, type, v -> v, v -> v);
        }

        /** The text of the literal, inside its quotes. */
        abstract String literal(T value);

        @Override
        public Converter<T, T> converter() {
            return identity;
        }

        @Override
        public void sql(BindingSQLContext<T> ctx) throws SQLException {
            if (ctx.render()
                    .paramType() == ParamType.INLINED) {
                // written in: a literal of jOOQ's own passes through java.sql too
                var value = ctx.value();
                if (value == null) {
                    ctx.render()
                            .sql("null");
                } else {
                    ctx.render()
                            .sql(keyword)
                            .sql(" '")
                            .sql(literal(value))
                            .sql("'");
                }
            } else if (ctx.render()
                    .castMode() == RenderContext.CastMode.NEVER) {
                ctx.render()
                        .sql(ctx.variable());
            } else {
                // typed, as jOOQ's own: where nothing else says the type (a value selected, H2's MERGE), the
                // database cannot tell it
                ctx.render()
                        .sql("cast(")
                        .sql(ctx.variable())
                        .sql(" as ")
                        .sql(typeName)
                        .sql(")");
            }
        }

        @Override
        public void register(BindingRegisterContext<T> ctx) throws SQLException {
            ctx.statement()
                    .registerOutParameter(ctx.index(), sqlType);
        }

        @Override
        public void set(BindingSetStatementContext<T> ctx) throws SQLException {
            var value = ctx.value();
            if (value == null) {
                ctx.statement()
                        .setNull(ctx.index(), sqlType);
            } else {
                ctx.statement()
                        .setObject(ctx.index(), value);
            }
        }

        @Override
        public void get(BindingGetResultSetContext<T> ctx) throws SQLException {
            ctx.value(ctx.resultSet()
                    .getObject(ctx.index(), type));
        }

        @Override
        public void get(BindingGetStatementContext<T> ctx) throws SQLException {
            ctx.value(ctx.statement()
                    .getObject(ctx.index(), type));
        }

        @Override
        public void set(BindingSetSQLOutputContext<T> ctx) throws SQLException {
            throw new SQLFeatureNotSupportedException("a " + keyword + " in a user-defined type");
        }

        @Override
        public void get(BindingGetSQLInputContext<T> ctx) throws SQLException {
            throw new SQLFeatureNotSupportedException("a " + keyword + " in a user-defined type");
        }
    }
}
