package br.com.wdc.framework.jooq;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLFeatureNotSupportedException;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Bytes bound with {@code setBytes}: no {@code Blob} is made on the connection, whatever writes them. */
public class BinaryTest {

    private static final Table<Record> PICTURE = DSL.table(DSL.name("PICTURE"));
    private static final Field<Long> ID = DSL.field(DSL.name("ID"), SQLDataType.BIGINT);
    private static final Field<byte[]> IMAGE = DSL.field(DSL.name("IMAGE"), Binary.BYTES);
    private static final Field<byte[]> IMAGE_BY_JOOQ = DSL.field(DSL.name("IMAGE"), SQLDataType.VARBINARY);

    private Connection connection;
    private DSLContext dsl;

    @Before
    public void open() throws Exception {
        var h2 = DriverManager.getConnection("jdbc:h2:mem:bytes" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        try (var statement = h2.createStatement()) {
            statement.execute("CREATE TABLE PICTURE (ID BIGINT PRIMARY KEY, IMAGE VARBINARY(1000))");
        }
        // a connection that makes no Blob, and its statements take none: what binds through one fails
        this.connection = refusingBlobs(h2);
        this.dsl = DSL.using(this.connection, SQLDialect.H2);
    }

    private static Connection refusingBlobs(Connection h2) {
        var holder = new Connection[1];
        holder[0] = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] { Connection.class }, (proxy, method, args) -> {
                    if (method.getName()
                            .equals("createBlob")) {
                        throw new SQLFeatureNotSupportedException("no Blob");
                    }
                    var answer = invoke(h2, method, args);
                    return answer instanceof PreparedStatement statement ? refusingBlobs(statement, holder[0]) : answer;
                });
        return holder[0];
    }

    private static PreparedStatement refusingBlobs(PreparedStatement statement, Connection connection) {
        return (PreparedStatement) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] { PreparedStatement.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "setBlob" -> throw new SQLFeatureNotSupportedException("no Blob");
                    case "getConnection" -> connection;
                    default -> invoke(statement, method, args);
                });
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    @After
    public void close() throws Exception {
        this.connection.close();
    }

    @Test
    public void bytesWrittenAndRead_makeNoBlob() {
        var bytes = new byte[] { 1, 2, 3, (byte) 0xFF };

        dsl.insertInto(PICTURE)
                .set(ID, 1L)
                .set(IMAGE, bytes)
                .execute();
        assertArrayEquals(bytes, dsl.select(IMAGE)
                .from(PICTURE)
                .where(ID.eq(1L))
                .fetchOne(IMAGE));

        var other = new byte[] { 9, 8 };
        dsl.update(PICTURE)
                .set(IMAGE, other)
                .where(ID.eq(1L))
                .execute();
        assertEquals("a condition written by hand", 1, dsl.fetchCount(PICTURE, IMAGE.eq(other)));
        assertEquals("a value with no column, made by Binary.value", 1, dsl.fetchCount(PICTURE,
                DSL.field(DSL.name("IMAGE"), byte[].class)
                        .eq(Binary.value(other))));

        dsl.update(PICTURE)
                .set(IMAGE, (byte[]) null)
                .where(ID.eq(1L))
                .execute();
        assertNull(dsl.select(IMAGE)
                .from(PICTURE)
                .fetchOne(IMAGE));
    }

    @Test
    public void bytesInlined_areAHexadecimalLiteral() {
        var sql = dsl.renderInlined(dsl.insertInto(PICTURE)
                .set(ID, 1L)
                .set(IMAGE, new byte[] { 10, (byte) 0xAB }));
        dsl.execute(sql);
        assertArrayEquals(new byte[] { 10, (byte) 0xAB }, dsl.select(IMAGE)
                .from(PICTURE)
                .fetchOne(IMAGE));
    }

    @Test
    public void jooqsOwnBinding_makesABlob_whichThisConnectionRefuses() {
        assertThrows(Exception.class, () -> dsl.insertInto(PICTURE)
                .set(ID, 2L)
                .set(IMAGE_BY_JOOQ, new byte[] { 1 })
                .execute());
    }
}
