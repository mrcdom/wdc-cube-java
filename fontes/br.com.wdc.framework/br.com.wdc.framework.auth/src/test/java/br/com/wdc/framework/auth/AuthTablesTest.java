package br.com.wdc.framework.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.migration.MigrationLog;
import br.com.wdc.framework.migration.MigrationRunner;

/** The tables of sign-in and sessions: made by their migration, under the names the application chose. */
public class AuthTablesTest {

    private Connection connection;
    private DSLContext dsl;

    @Before
    public void open() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:auth_" + System.nanoTime(), "sa", "");
        dsl = DSL.using(connection, SQLDialect.H2);
        MigrationLog.DEFAULT.create(dsl);
    }

    @After
    public void close() throws SQLException {
        connection.close();
    }

    private Set<String> tables() {
        return dsl.meta()
                .getTables()
                .stream()
                .map(table -> table.getName()
                        .toUpperCase())
                .collect(Collectors.toSet());
    }

    @Test
    public void theMigration_makesTheFourTables_onceEvenWhenListedAgain() throws SQLException {
        dsl.execute("CREATE TABLE EN_USER (ID BIGINT PRIMARY KEY)");
        var runner = new MigrationRunner(connection, dsl);

        runner.run(List.of(AuthTables.DEFAULT.migration(dsl)));
        runner.run(List.of(AuthTables.DEFAULT.migration(dsl)));

        assertTrue(tables().containsAll(Set.of("EN_USER_SESSION", "EN_AUTH_NONCE", "EN_LOGIN_FAILURE",
                "EN_PERSISTENT_LOGIN")));
        assertEquals(4, runner.executedSteps("AuthTables")
                .size());
    }

    @Test
    public void onADatabaseThatHasTheTables_theStepsAreOnlyRecorded() throws SQLException {
        dsl.execute("CREATE TABLE EN_USER (ID BIGINT PRIMARY KEY)");
        // made before, by the application itself: the migration keeps them as they are
        dsl.execute("CREATE TABLE EN_AUTH_NONCE (NONCE VARCHAR(64) PRIMARY KEY, USERNAME VARCHAR(100) NOT NULL, "
                + "EXPIRES_AT TIMESTAMP NOT NULL, KEPT INT)");

        new MigrationRunner(connection, dsl).run(AuthTables.DEFAULT.migration(dsl));

        assertEquals(1, dsl.fetchCount(DSL.table("INFORMATION_SCHEMA.COLUMNS"),
                DSL.field("TABLE_NAME").eq("EN_AUTH_NONCE").and(DSL.field("COLUMN_NAME").eq("KEPT"))));
    }

    @Test
    public void anotherPrefixAndUsersTable_nameTheTables_andTheSessionsReferToTheUsers() throws SQLException {
        dsl.execute("CREATE TABLE PS_ACCOUNT (ACCOUNT_ID BIGINT PRIMARY KEY)");
        dsl.execute("INSERT INTO PS_ACCOUNT VALUES (7)");
        var tables = AuthTables.prefixed("PS_")
                .withUsers("PS_ACCOUNT", "ACCOUNT_ID");

        new MigrationRunner(connection, dsl).run(tables.migration(dsl));

        assertTrue(tables().containsAll(Set.of("PS_USER_SESSION", "PS_AUTH_NONCE", "PS_LOGIN_FAILURE",
                "PS_PERSISTENT_LOGIN")));
        assertFalse(tables().contains("EN_USER_SESSION"));
        var t = tables.userSession;
        dsl.insertInto(t.table, t.sessionId, t.userId, t.userName, t.refreshToken, t.expiresAt)
                .values("s-1", 7L, "jdoe", "r-1", LocalDateTime.now())
                .execute();
        assertThrows(DataAccessException.class, () -> dsl.insertInto(t.table, t.sessionId, t.userId, t.userName,
                t.refreshToken, t.expiresAt)
                .values("s-2", 8L, "nobody", "r-2", LocalDateTime.now())
                .execute());
    }

    @Test
    public void theStores_workOnTheTablesByTheirNames() throws SQLException {
        dsl.execute("CREATE TABLE PS_ACCOUNT (ACCOUNT_ID BIGINT PRIMARY KEY)");
        var tables = AuthTables.prefixed("PS_")
                .withUsers("PS_ACCOUNT", "ACCOUNT_ID");
        new MigrationRunner(connection, dsl).run(tables.migration(dsl));
        var nonces = new NonceStore(() -> dsl, tables);

        var issued = nonces.generate("jdoe");

        assertTrue(nonces.consume(issued.nonce(), "jdoe"));
        assertFalse("a nonce is spent once", nonces.consume(issued.nonce(), "jdoe"));
    }

    @Test
    public void aSessionReadBack_fromTheDatabase_isTheOneWritten() throws SQLException {
        dsl.execute("CREATE TABLE PS_ACCOUNT (ACCOUNT_ID BIGINT PRIMARY KEY)");
        dsl.execute("INSERT INTO PS_ACCOUNT VALUES (7)");
        var tables = AuthTables.prefixed("PS_")
                .withUsers("PS_ACCOUNT", "ACCOUNT_ID");
        new MigrationRunner(connection, dsl).run(tables.migration(dsl));
        var sessions = new SessionStore(() -> dsl, tables.userSession);
        var expiresAt = Instant.parse("2026-12-26T12:30:00Z");
        var written = new AccessContext("s-1", 7L, "jdoe", Set.of("ADMIN", "CUSTOMER"), expiresAt, "r-1");

        sessions.insert(written);

        for (var read : List.of(sessions.findBySessionId("s-1"), sessions.findByRefreshToken("r-1"))) {
            assertEquals("s-1", read.sessionId());
            assertEquals(Long.valueOf(7L), read.userId());
            assertEquals("jdoe", read.userName());
            assertEquals(Set.of("ADMIN", "CUSTOMER"), read.roles());
            assertEquals(expiresAt, read.expiresAt());
            assertEquals("r-1", read.refreshToken());
        }
    }

    @Test
    public void aNameThatIsNotLettersDigitsAndUnderscores_isRefused() {
        assertThrows(IllegalArgumentException.class, () -> AuthTables.prefixed("PS; DROP TABLE X; --"));
        assertThrows(IllegalArgumentException.class, () -> AuthTables.DEFAULT.withUsers("EN_USER", "ID)"));
    }

    /** An empty prefix would name its constraints and indexes as the default does, and the schema holds those once. */
    @Test
    public void anEmptyPrefix_isRefused() {
        assertThrows(IllegalArgumentException.class, () -> AuthTables.prefixed(""));
    }

    /** The default keeps the migration's name a database has recorded; another prefix is a migration of its own. */
    @Test
    public void twoPrefixesInOneDatabase_areTwoMigrations_eachWithItsTables() throws SQLException {
        dsl.execute("CREATE TABLE EN_USER (ID BIGINT PRIMARY KEY)");
        var runner = new MigrationRunner(connection, dsl);

        runner.run(AuthTables.DEFAULT.migration(dsl));
        runner.run(AuthTables.prefixed("PS_")
                .migration(dsl));

        assertEquals("AuthTables", AuthTables.DEFAULT.migration(dsl)
                .name());
        assertTrue(tables().containsAll(Set.of("EN_USER_SESSION", "EN_AUTH_NONCE", "EN_LOGIN_FAILURE",
                "EN_PERSISTENT_LOGIN", "PS_USER_SESSION", "PS_AUTH_NONCE", "PS_LOGIN_FAILURE", "PS_PERSISTENT_LOGIN")));
    }

    @Test
    public void theStamp_isTheStoresDigest_partByPart() {
        // each part with its length: parts that run into one another give another digest
        assertFalse(AuthUsers.stamp("ab", "c")
                .equals(AuthUsers.stamp("a", "bc")));
        assertEquals(AuthUsers.stamp("jdoe", null), AuthUsers.stamp("jdoe", ""));
    }
}
