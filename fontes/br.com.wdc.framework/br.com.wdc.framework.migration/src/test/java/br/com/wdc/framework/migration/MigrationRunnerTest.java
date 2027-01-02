package br.com.wdc.framework.migration;

import static br.com.wdc.framework.migration.Migration.step;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class MigrationRunnerTest {

    private Connection connection;
    private DSLContext dsl;
    private final List<String> ran = new ArrayList<>();

    @Before
    public void open() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:migration_" + System.nanoTime(), "sa", "");
        dsl = DSL.using(connection, SQLDialect.H2);
    }

    @After
    public void close() throws SQLException {
        connection.close();
    }

    private final class AddNotes implements Migration {

        @Override
        public List<Step> steps() {
            return List.of(
                    step("table", () -> {
                        ran.add("table");
                        dsl.execute("CREATE TABLE NOTES (ID BIGINT PRIMARY KEY)");
                    }),
                    step("row", () -> {
                        ran.add("row");
                        dsl.execute("INSERT INTO NOTES (ID) VALUES (1)");
                    }));
        }
    }

    @Test
    public void eachStepRunsOnce_andIsRecordedUnderItsMigration() throws SQLException {
        MigrationLog.DEFAULT.create(dsl);
        var runner = new MigrationRunner(connection);

        runner.run(List.of(new AddNotes()));
        runner.run(new AddNotes());

        assertEquals(List.of("table", "row"), ran);
        assertEquals(Set.of("table", "row"), runner.executedSteps("AddNotes"));
        assertEquals(2, dsl.fetchCount(DSL.table(DSL.unquotedName("EN_MIGRATION_LOG"))));
    }

    @Test
    public void aLogOfItsOwnName_isMadeAndUsed() throws SQLException {
        var log = MigrationLog.named("APP_SCHEMA_LOG", "APP_SCHEMA_LOG_SEQ");
        log.create(dsl);
        log.create(dsl);

        new MigrationRunner(connection, log).run(new AddNotes());

        assertEquals(2, dsl.fetchCount(DSL.table(DSL.unquotedName("APP_SCHEMA_LOG"))));
        assertEquals("UK_APP_SCHEMA_LOG_STEP", log.uniqueStep());
    }

    @Test
    public void aStepThatFails_leavesNoRecord_andRunsAgainNextTime() throws SQLException {
        MigrationLog.DEFAULT.create(dsl);
        dsl.execute("CREATE TABLE NOTES (ID BIGINT PRIMARY KEY)");
        var failing = new Migration() {
            @Override
            public String name() {
                return "Failing";
            }

            @Override
            public List<Step> steps() {
                return List.of(step("twice", () -> {
                    dsl.execute("INSERT INTO NOTES (ID) VALUES (7)");
                    dsl.execute("INSERT INTO NOTES (ID) VALUES (7)");
                }));
            }
        };
        var runner = new MigrationRunner(connection);

        var failure = assertThrows(SQLException.class, () -> runner.run(failing));

        assertTrue(failure.getMessage(), failure.getMessage().contains("Failing.twice"));
        assertEquals(Set.of(), runner.executedSteps("Failing"));
        assertEquals("its change went back with it", 0, dsl.fetchCount(DSL.table(DSL.unquotedName("NOTES"))));
    }

    /** Turning the autocommit on again commits what is pending: an error that is not rolled back leaves the step halfway. */
    @Test
    public void aStepThatEndsInAnError_leavesNothingBehind() throws SQLException {
        MigrationLog.DEFAULT.create(dsl);
        dsl.execute("CREATE TABLE NOTES (ID BIGINT PRIMARY KEY)");
        var error = new NoClassDefFoundError("a class the step needs");
        var failing = new Migration() {
            @Override
            public String name() {
                return "Failing";
            }

            @Override
            public List<Step> steps() {
                return List.of(step("halfway", () -> {
                    dsl.execute("INSERT INTO NOTES (ID) VALUES (7)");
                    throw error;
                }));
            }
        };
        var runner = new MigrationRunner(connection);

        assertSame(error, assertThrows(NoClassDefFoundError.class, () -> runner.run(failing)));

        assertEquals(Set.of(), runner.executedSteps("Failing"));
        assertEquals("its change went back with it", 0, dsl.fetchCount(DSL.table(DSL.unquotedName("NOTES"))));
        assertTrue(connection.getAutoCommit());
    }

    @Test
    public void aNameThatIsNoPlainIdentifier_isRefused() {
        assertThrows(IllegalArgumentException.class, () -> MigrationLog.named("LOG; DROP TABLE X", "SQ"));
    }
}
