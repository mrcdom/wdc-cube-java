package br.com.wdc.framework.jooq;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Types;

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
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

/**
 * Bytes ({@code byte[]}, a {@code VARBINARY}, {@code BYTEA} or {@code BLOB}) bound to a statement with
 * {@code setBytes} and read with {@code getBytes}.
 *
 * <p>
 * jOOQ binds bytes on H2 as a {@code Blob} it makes on the connection ({@code createBlob}), which H2 keeps in the
 * session until its {@code LOB_TIMEOUT} (5 minutes by default): with a pool the connections stay open, and every image
 * written stays twice in memory meanwhile. {@code GenerateJooqSchema} gives every binary column this type, so whatever
 * uses a generated column binds through it; a value with no column ({@code DSL.val(bytes)}) binds through jOOQ's own
 * unless it is made with {@link #value}.
 * </p>
 */
public final class Binary {

    /** {@code VARBINARY}, bound with {@code setBytes} and read with {@code getBytes}. */
    public static final DataType<byte[]> BYTES = SQLDataType.VARBINARY.asConvertedDataType(new BytesBinding());

    private Binary() {
    }

    /** {@code bytes} as a bind value of {@link #BYTES}. */
    public static Field<byte[]> value(byte[] bytes) {
        return DSL.val(bytes, BYTES);
    }

    /** The binding of a binary column; {@code GenerateJooqSchema} names it. */
    public static final class BytesBinding implements Binding<byte[], byte[]> {

        private static final long serialVersionUID = 1L;

        private static final Converter<byte[], byte[]> IDENTITY = Converter.ofNullable(byte[].class, byte[].class,
                v -> v, v -> v);

        @Override
        public Converter<byte[], byte[]> converter() {
            return IDENTITY;
        }

        @Override
        public void sql(BindingSQLContext<byte[]> ctx) throws SQLException {
            if (ctx.render()
                    .paramType() == ParamType.INLINED) {
                // written in: a hexadecimal literal, which H2 and PostgreSQL both read
                var value = ctx.value();
                ctx.render()
                        .visit(value == null ? DSL.inline((Object) null) : DSL.inline(value));
            } else {
                ctx.render()
                        .sql(ctx.variable());
            }
        }

        @Override
        public void register(BindingRegisterContext<byte[]> ctx) throws SQLException {
            ctx.statement()
                    .registerOutParameter(ctx.index(), Types.VARBINARY);
        }

        @Override
        public void set(BindingSetStatementContext<byte[]> ctx) throws SQLException {
            var value = ctx.value();
            if (value == null) {
                ctx.statement()
                        .setNull(ctx.index(), Types.VARBINARY);
            } else {
                ctx.statement()
                        .setBytes(ctx.index(), value);
            }
        }

        @Override
        public void get(BindingGetResultSetContext<byte[]> ctx) throws SQLException {
            ctx.value(ctx.resultSet()
                    .getBytes(ctx.index()));
        }

        @Override
        public void get(BindingGetStatementContext<byte[]> ctx) throws SQLException {
            ctx.value(ctx.statement()
                    .getBytes(ctx.index()));
        }

        @Override
        public void set(BindingSetSQLOutputContext<byte[]> ctx) throws SQLException {
            throw new SQLFeatureNotSupportedException("bytes in a user-defined type");
        }

        @Override
        public void get(BindingGetSQLInputContext<byte[]> ctx) throws SQLException {
            throw new SQLFeatureNotSupportedException("bytes in a user-defined type");
        }
    }
}
