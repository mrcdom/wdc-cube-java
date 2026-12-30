package br.com.wdc.framework.auth;

import static org.junit.Assert.assertEquals;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import org.jooq.DSLContext;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.impl.DefaultConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.migration.MigrationLog;
import br.com.wdc.framework.migration.MigrationRunner;

/**
 * Two first failures of one account together, over a DSL without the framework's data guard: the row the attempt did
 * not find is written by the other one before it writes it, and jOOQ's own constraint violation is taken as the
 * framework's is — the attempt reads the row again and counts on it.
 */
public class LoginThrottleRaceTest {

    private Connection connection;
    private DSLContext plain;

    @Before
    public void open() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:throttle_" + System.nanoTime(), "sa", "");
        plain = DSL.using(connection, SQLDialect.H2);
        MigrationLog.DEFAULT.create(plain);
        plain.execute("CREATE TABLE EN_USER (ID BIGINT PRIMARY KEY)");
        new MigrationRunner(connection, plain).run(AuthTables.DEFAULT.migration(plain));
    }

    @After
    public void close() throws SQLException {
        connection.close();
    }

    @Test
    public void aRowWrittenByAnotherAttempt_beforeThisOneWritesIt_isReadAgain_andCounted() {
        var t = AuthTables.DEFAULT.loginFailure;
        new LoginThrottle(() -> plain, AuthTables.DEFAULT, LoginThrottle.Policy.DEFAULT).attempt("jdoe");
        var kept = plain.selectFrom(t.table)
                .fetchOne();
        kept.changed(true); // written back whole

        // the attempt finds no row (taken away before its read), and the other attempt writes it before this one does
        var steps = new int[2]; // the reads, the plain inserts
        var racing = DSL.using(new DefaultConfiguration().set(connection)
                .set(SQLDialect.H2)
                .set(new ExecuteListener() {

                    @Override
                    public void executeStart(ExecuteContext ctx) {
                        var sql = ctx.sql()
                                .toLowerCase();
                        if (sql.startsWith("select") && steps[0]++ == 0) {
                            plain.deleteFrom(t.table)
                                    .execute();
                        } else if (sql.startsWith("insert") && steps[1]++ == 0) {
                            // the first INSERT after the read (H2 writes the ON CONFLICT one as a MERGE)
                            plain.insertInto(t.table)
                                    .set(kept)
                                    .execute();
                        }
                    }
                }));

        new LoginThrottle(() -> racing, AuthTables.DEFAULT, LoginThrottle.Policy.DEFAULT).attempt("jdoe");

        assertEquals("read again, and counted on the other's", 2, plain.select(t.failures)
                .from(t.table)
                .fetchOne()
                .value1()
                .intValue());
    }
}
