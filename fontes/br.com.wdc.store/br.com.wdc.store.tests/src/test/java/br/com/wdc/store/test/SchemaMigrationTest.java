package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;

import br.com.wdc.framework.api.security.ScramVerifier;
import br.com.wdc.framework.api.security.PasswordVerifiers;
import br.com.wdc.store.scripts.sgbd.DBCreate;
import br.com.wdc.framework.migration.Migration;
import br.com.wdc.framework.migration.MigrationRunner;

/**
 * The schema's migrations: a new database records each step as run; one made before the migration log gets the
 * baseline and the migrations after it, keeping what it holds; a second start runs nothing; a step that fails leaves
 * nothing recorded, and runs again on the next start; and a session or a persistent sign-in refers to its user.
 */
public class SchemaMigrationTest {

    private static final AtomicInteger NAMES = new AtomicInteger();

    private final List<Connection> opened = new ArrayList<>();

    @After
    public void closeTheDatabases() throws SQLException {
        for (var connection : opened) {
            connection.close();
        }
    }

    // :: a new database

    @Test
    public void aNewDatabase_recordsEveryStep() throws SQLException {
        var connection = newDatabase();

        var create = create(connection);

        assertEquals(stepsOf(create), recorded(connection));
    }

    @Test
    public void aSecondStart_runsNothing() throws SQLException {
        var connection = newDatabase();
        create(connection);
        var log = log(connection);

        create(connection);

        assertEquals(log, log(connection));
    }

    @Test
    public void aSessionOfNoUser_isRefused() throws SQLException {
        var connection = newDatabase();
        create(connection);

        assertThrows(SQLException.class, () -> execute(connection, sessionOf(99, "s-1")));
        assertThrows(SQLException.class, () -> execute(connection, persistentSignInOf(99, "p-1")));
    }

    @Test
    public void aUserWithRowsReferringToIt_isNotDeletedFromUnderThem() throws SQLException {
        var connection = newDatabase();
        create(connection);
        execute(connection, userOf(1, "jdoe"));
        execute(connection, sessionOf(1, "s-1"));
        execute(connection, persistentSignInOf(1, "p-1"));

        assertThrows("the user has sessions", SQLException.class,
                () -> execute(connection, "DELETE FROM EN_USER WHERE ID = 1"));
    }

    // :: a database from before the log

    /**
     * The schema as it was before the log: what {@code DBCreate} makes, without the log, with the sessions' key pair,
     * and without the sessions' and the persistent sign-ins' foreign keys. It holds a user, a session and a persistent sign-in of that user, and a
     * session and a persistent sign-in of a user no longer there.
     */
    private Connection databaseFromBefore() throws SQLException {
        var connection = newDatabase();
        create(connection);
        execute(connection, "DROP TABLE EN_MIGRATION_LOG");
        execute(connection, "DROP SEQUENCE SQ_MIGRATION_LOG");
        execute(connection, "ALTER TABLE EN_USER_SESSION DROP CONSTRAINT FK_USER_SESSION_USER");
        execute(connection, "ALTER TABLE EN_PERSISTENT_LOGIN DROP CONSTRAINT FK_PERSISTENT_LOGIN_USER");
        execute(connection, "ALTER TABLE EN_USER_SESSION ADD COLUMN PUBLIC_KEY VARCHAR(1000)");
        execute(connection, "ALTER TABLE EN_USER_SESSION ADD COLUMN PRIVATE_KEY VARCHAR(4000)");
        execute(connection, "ALTER TABLE EN_USER ALTER COLUMN USERNAME_KEY SET DATA TYPE VARCHAR(255)");
        execute(connection, "ALTER TABLE EN_AUTH_NONCE ALTER COLUMN NONCE SET DATA TYPE VARCHAR(36)");
        execute(connection, userOf(1, "jdoe"));
        execute(connection, sessionOf(1, "kept"));
        execute(connection, persistentSignInOf(1, "kept"));
        execute(connection, sessionOf(2, "orphan"));
        execute(connection, persistentSignInOf(2, "orphan"));
        return connection;
    }

    @Test
    public void aDatabaseFromBefore_getsTheBaselineAndTheMigrationsAfterIt() throws SQLException {
        var connection = databaseFromBefore();

        var create = create(connection);

        assertEquals(stepsOf(create), recorded(connection));
        assertTrue(recorded(connection).contains("Migration0001Baseline.step01_schemaWhenTheLogCameIn"));
        assertEquals("its data stays", "jdoe", single(connection, "SELECT USERNAME FROM EN_USER WHERE ID = 1"));
        assertEquals(List.of("kept"), column(connection, "SELECT SESSION_ID FROM EN_USER_SESSION"));
        assertEquals("no key pair", List.of(), column(connection, "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS"
                + " WHERE TABLE_NAME = 'EN_USER_SESSION' AND COLUMN_NAME IN ('PUBLIC_KEY', 'PRIVATE_KEY')"));
        assertEquals(List.of("kept"), column(connection, "SELECT TOKEN_HASH FROM EN_PERSISTENT_LOGIN"));
        assertThrows(SQLException.class, () -> execute(connection, sessionOf(2, "again")));
        assertThrows(SQLException.class, () -> execute(connection, persistentSignInOf(2, "again")));
        assertEquals("the login's key is twice the login's width", "510", single(connection, "SELECT "
                + "CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'EN_USER' AND "
                + "COLUMN_NAME = 'USERNAME_KEY'"));
        assertEquals("the nonce has room for 24 random bytes in Base64", "64", single(connection, "SELECT "
                + "CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'EN_AUTH_NONCE' AND "
                + "COLUMN_NAME = 'NONCE'"));
    }

    @Test
    public void aDatabaseFromBefore_startedTwice_runsNothingTheSecondTime() throws SQLException {
        var connection = databaseFromBefore();
        create(connection);
        var log = log(connection);

        create(connection);

        assertEquals(log, log(connection));
    }

    /**
     * A database of an earlier version still: no login key, passwords stored as MD5 digests. The baseline makes what it
     * lacks.
     */
    @Test
    public void anOlderDatabase_getsWhatItLacksOfTheBaseline() throws SQLException {
        var connection = newDatabase();
        execute(connection, """
                CREATE TABLE EN_USER (
                    ID BIGINT NOT NULL,
                    USERNAME VARCHAR(255) NOT NULL,
                    PASSWORD CHAR(32) NOT NULL,
                    NAME VARCHAR(255) NOT NULL,
                    ROLES VARCHAR(255),
                    CONSTRAINT PK_USER PRIMARY KEY (ID)
                )""");
        execute(connection, "CREATE SEQUENCE SQ_USER START WITH 2 INCREMENT BY 1");
        execute(connection, "INSERT INTO EN_USER VALUES (1, 'JDoe', '" + "-1a2b3c" + "', 'John Doe', 'CUSTOMER')");

        var create = create(connection);

        assertEquals(stepsOf(create), recorded(connection));
        assertEquals("jdoe", single(connection, "SELECT USERNAME_KEY FROM EN_USER WHERE ID = 1"));
        assertNotNull("the digest became a verifier",
                ScramVerifier.parse(single(connection, "SELECT PASSWORD FROM EN_USER WHERE ID = 1")));
    }

    // :: the runner

    @Test
    public void aFailedStep_isNotRecorded_andRunsAgain() throws SQLException {
        var connection = newDatabase();
        create(connection);
        execute(connection, "CREATE TABLE T_PROBE (N INT)");
        var dsl = DSL.using(connection, SQLDialect.H2);
        var fail = new boolean[] { true };
        Migration probe = new Migration() {
            @Override
            public String name() {
                return "ProbeMigration";
            }

            @Override
            public List<Step> steps() {
                return List.of(Migration.step("step01_writeThenFail", () -> {
                    dsl.execute("INSERT INTO T_PROBE VALUES (1)");
                    if (fail[0]) {
                        throw new IllegalStateException("refused");
                    }
                }));
            }
        };

        assertThrows(SQLException.class, () -> new MigrationRunner(connection, dsl).run(probe));
        assertEquals("nothing it wrote stays", "0", single(connection, "SELECT COUNT(*) FROM T_PROBE"));
        assertFalse(recorded(connection).contains("ProbeMigration.step01_writeThenFail"));

        fail[0] = false;
        new MigrationRunner(connection, dsl).run(probe);
        new MigrationRunner(connection, dsl).run(probe);

        assertEquals("run once", "1", single(connection, "SELECT COUNT(*) FROM T_PROBE"));
        assertTrue(recorded(connection).contains("ProbeMigration.step01_writeThenFail"));
    }

    // -------------------------------------------------------------------------

    private Connection newDatabase() throws SQLException {
        var connection = DriverManager.getConnection(
                "jdbc:h2:mem:schema-migration-" + NAMES.incrementAndGet() + ";DB_CLOSE_DELAY=-1", "sa", "sa");
        opened.add(connection);
        return connection;
    }

    private static DBCreate create(Connection connection) throws SQLException {
        return new DBCreate()
                .withConnection(connection)
                .withSkipReset()
                .run();
    }

    /** Every step of the migrations, as the log records it: {@code <migration>.<step>}. */
    private static Set<String> stepsOf(DBCreate create) {
        var steps = new TreeSet<String>();
        for (var migration : create.migrations()) {
            for (var step : migration.steps()) {
                steps.add(migration.name() + "." + step.name());
            }
        }
        return steps;
    }

    private static Set<String> recorded(Connection connection) throws SQLException {
        return new TreeSet<>(column(connection, "SELECT SCRIPT_NAME || '.' || STEP_NAME FROM EN_MIGRATION_LOG"));
    }

    /** The whole log, row by row: the id, the step and when it ran. */
    private static List<String> log(Connection connection) throws SQLException {
        return column(connection, "SELECT ID || ' ' || SCRIPT_NAME || '.' || STEP_NAME || ' ' || EXECUTED_AT"
                + " FROM EN_MIGRATION_LOG ORDER BY ID");
    }

    private static String userOf(long id, String login) {
        return "INSERT INTO EN_USER (ID, USERNAME, USERNAME_KEY, PASSWORD, NAME) VALUES (" + id + ", '" + login + "', '"
                + login + "', '" + PasswordVerifiers.fromPassword(login) + "', 'A user')";
    }

    private static String sessionOf(long userId, String sessionId) {
        return "INSERT INTO EN_USER_SESSION (SESSION_ID, USERID, USERNAME, REFRESH_TOKEN, EXPIRES_AT) VALUES ('"
                + sessionId + "', " + userId + ", 'someone', 'r-" + sessionId + "', CURRENT_TIMESTAMP)";
    }

    private static String persistentSignInOf(long userId, String tokenHash) {
        return "INSERT INTO EN_PERSISTENT_LOGIN (TOKEN_HASH, USERID, STAMP, EXPIRES_AT) VALUES ('" + tokenHash + "', "
                + userId + ", 'stamp', CURRENT_TIMESTAMP)";
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var st = connection.createStatement()) {
            st.execute(sql);
        }
    }

    private static List<String> column(Connection connection, String sql) throws SQLException {
        var values = new ArrayList<String>();
        try (var st = connection.createStatement();
                var rs = st.executeQuery(sql)) {
            while (rs.next()) {
                values.add(rs.getString(1));
            }
        }
        return values;
    }

    private static String single(Connection connection, String sql) throws SQLException {
        var values = column(connection, sql);
        assertEquals(sql, 1, values.size());
        return values.get(0);
    }
}
