package br.com.wdc.framework.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.migration.MigrationLog;
import br.com.wdc.framework.migration.MigrationRunner;

/**
 * A sign-in reads its user again once its session is open, to catch a change committed meanwhile. When that step, or
 * one after it, fails, the session it opened is ended: no one holds it, and it would stay open until it expired.
 */
public class SessionOpenedThenFailedTest {

    private static final AuthUser JDOE = new AuthUser(7, "jdoe", "John Doe", null, List.of("CUSTOMER"), "s-1");

    private Connection connection;
    private DSLContext dsl;

    @Before
    public void open() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:opened_" + System.nanoTime(), "sa", "");
        dsl = DSL.using(connection, SQLDialect.H2);
        MigrationLog.DEFAULT.create(dsl);
        dsl.execute("CREATE TABLE EN_USER (ID BIGINT PRIMARY KEY)");
        dsl.execute("INSERT INTO EN_USER VALUES (7)");
        new MigrationRunner(connection).run(AuthTables.DEFAULT.migration(dsl));
    }

    @After
    public void close() throws SQLException {
        connection.close();
    }

    private int sessions() {
        return dsl.fetchCount(AuthTables.DEFAULT.userSession.table);
    }

    @Test
    public void aResumeWhoseUserCannotBeReadAgain_endsTheSessionItOpened() {
        var reads = new AtomicInteger();
        var failure = new IllegalStateException("the users are away");
        var users = new AuthUsers() {

            @Override
            public AuthUser byLogin(String login) {
                return JDOE;
            }

            @Override
            public AuthUser byId(long userId) {
                if (reads.incrementAndGet() > 1) {
                    throw failure; // the read after the session opened
                }
                return JDOE;
            }
        };
        var service = new AuthenticationServiceImpl(new AuthSettings(users, "a-secret-for-the-test-of-32-bytes-or-more", () -> dsl,
                new EvictionScheduleTest.RecordingScheduler()));
        var token = new PersistentLogins(() -> dsl, AuthTables.DEFAULT).create(7, "s-1");

        var thrown = assertThrows(IllegalStateException.class, () -> service.resume(token));

        assertSame(failure, thrown);
        assertEquals(2, reads.get());
        assertEquals("the session it opened is ended", 0, sessions());
    }
}
