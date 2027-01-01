package br.com.wdc.store.test.security;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Base64;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.security.PasswordVerifiers;
import br.com.wdc.framework.domain.exception.ConstraintViolationException;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.domain.security.LoginKey;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.repository.UserRepositoryImpl;
import br.com.wdc.store.scripts.sgbd.DBCreate;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A login is unique whatever its case and surrounding spaces: a second "Admin" is refused, a sign-in finds the user
 * however the login is written, and the made-up salt of a user that does not exist is the same for each spelling, as
 * the real one is. A database from before gets the logins made unique — or, when two are the same login, nothing
 * changes and the start stops — and its sessions lose the key pair they kept, and go on.
 */
public class LoginUniquenessTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    @Test
    public void aSecondUserWithTheSameLogin_whateverTheCase_isRefused() {
        assertThrows(ConstraintViolationException.class, () -> UserRepository.BEAN.get()
                .insert(new User()
                        .withUserName(" JDoe ")
                        .withPassword(PasswordVerifiers.fromPassword("other"))
                        .withName("Another John")));
    }

    /** The no-break space around a login is white space too: "jdoe\u00A0" is jdoe, not another user. */
    @Test
    public void aLoginWithANoBreakSpaceAround_isTheSameLogin() {
        assertEquals("jdoe", LoginKey.of("\u00A0JDoe\u2007"));
        assertThrows(ConstraintViolationException.class, () -> UserRepository.BEAN.get()
                .insert(new User()
                        .withUserName("jdoe\u00A0")
                        .withPassword(PasswordVerifiers.fromPassword("other"))
                        .withName("Another John")));
    }

    /** A login that could be stored and never signed in with is refused where it would be written. */
    @Test
    public void aLoginLongerThanItsLimit_isRefused_itsKeyIncluded() {
        var users = UserRepository.BEAN.get();
        var longest = "a".repeat(LoginKey.MAX_LENGTH);
        assertTrue(users.insert(new User()
                .withUserName(longest)
                .withPassword(PasswordVerifiers.fromPassword("long"))
                .withName("Longest")));

        assertThrows(InvalidRequestException.class, () -> users.insert(new User()
                .withUserName(longest + "a")
                .withPassword(PasswordVerifiers.fromPassword("long"))
                .withName("Too long")));
        // "\u0130" is one character whose lower case is two: the key outgrows the login
        assertThrows(InvalidRequestException.class, () -> users.insert(new User()
                .withUserName("a".repeat(LoginKey.MAX_LENGTH - 1) + "\u0130")
                .withPassword(PasswordVerifiers.fromPassword("long"))
                .withName("Its key too long")));
        assertThrows(InvalidRequestException.class, () -> users.update(new User()
                .withId(DBReset.JOHN_DOE_ID)
                .withUserName(longest + "a")));
    }

    @Test
    public void aSignIn_findsTheUser_howeverTheLoginIsWritten() {
        assertNotNull(RestSession.signIn("JDoe", "jdoe")
                .session()
                .accessToken());
        assertNotNull(RestSession.signIn(" jdoe ", "jdoe")
                .session()
                .accessToken());
    }

    @Test
    public void theSpellingsOfALogin_getTheSameSalt_whetherTheUserExistsOrNot() {
        var auth = AuthenticationService.BEAN.get();
        assertArrayEquals(salt(auth, "jdoe"), salt(auth, "JDOE"));
        assertArrayEquals(salt(auth, "nobody"), salt(auth, "NoBody "));
    }

    private static byte[] salt(AuthenticationService auth, String userName) {
        return Base64.getDecoder()
                .decode(auth.challenge(userName)
                        .salt());
    }

    // :: a database from before

    @Test
    public void aDatabaseFromBefore_getsItsLoginsMadeUnique_andItsSessionLoginWidened() throws SQLException {
        try (var connection = oldDatabase("login-upgrade", "jdoe", "Jroe")) {
            new DBCreate()
                    .withConnection(connection)
                    .withSkipReset()
                    .run();

            try (var st = connection.createStatement();
                    var rs = st.executeQuery("SELECT USERNAME_KEY FROM EN_USER ORDER BY ID")) {
                assertTrue(rs.next());
                assertEquals("jdoe", rs.getString(1));
                assertTrue(rs.next());
                assertEquals("jroe", rs.getString(1));
            }
            assertEquals(255, columnSize(connection, "EN_USER_SESSION", "USERNAME"));
        }
    }

    @Test
    public void aDatabaseFromBefore_dropsTheSessionsKeyPair_andKeepsItsSessions() throws SQLException {
        try (var connection = oldDatabase("session-key-pair", "jdoe", "jroe")) {
            try (var st = connection.createStatement()) {
                st.execute("INSERT INTO EN_USER_SESSION VALUES ('s-1', 1, 'jdoe', 'CUSTOMER', 'r-1', "
                        + "TIMESTAMP '2030-01-01 00:00:00', 'public', 'v1:private')");
            }
            new DBCreate()
                    .withConnection(connection)
                    .withSkipReset()
                    .run();

            assertEquals("no public key", -1, columnSize(connection, "EN_USER_SESSION", "PUBLIC_KEY"));
            assertEquals("no private key", -1, columnSize(connection, "EN_USER_SESSION", "PRIVATE_KEY"));
            try (var st = connection.createStatement();
                    var rs = st.executeQuery("SELECT REFRESH_TOKEN FROM EN_USER_SESSION WHERE SESSION_ID = 's-1'")) {
                assertTrue("the session stays", rs.next());
                assertEquals("r-1", rs.getString(1));
            }

            // a second start finds nothing to drop
            new DBCreate()
                    .withConnection(connection)
                    .withSkipReset()
                    .run();
        }
    }

    @Test
    public void aDatabaseWithTheSameLoginTwice_isLeftAsItIs_andTheStartStops() throws SQLException {
        try (var connection = oldDatabase("login-clash", "jdoe", "JDoe")) {
            var failed = assertThrows(SQLException.class, () -> new DBCreate()
                    .withConnection(connection)
                    .withSkipReset()
                    .run());
            var refused = failed.getCause();
            assertTrue(String.valueOf(refused), refused instanceof IllegalStateException && refused.getMessage()
                    .contains("JDoe"));
            assertEquals("no column added", -1, columnSize(connection, "EN_USER", "USERNAME_KEY"));
        }
    }

    /** A database as it was before: no login key, a session login of 100 characters, and a key pair per session. */
    private static Connection oldDatabase(String name, String firstLogin, String secondLogin) throws SQLException {
        var connection = DriverManager.getConnection("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1", "sa", "sa");
        try (var stmt = connection.createStatement()) {
            stmt.execute("""
                    CREATE TABLE EN_USER (
                        ID BIGINT NOT NULL,
                        USERNAME VARCHAR(255) NOT NULL,
                        PASSWORD VARCHAR(255) NOT NULL,
                        NAME VARCHAR(255) NOT NULL,
                        ROLES VARCHAR(255),
                        CONSTRAINT PK_USER PRIMARY KEY (ID)
                    )""");
            stmt.execute("CREATE SEQUENCE SQ_USER START WITH 3 INCREMENT BY 1");
            stmt.execute("""
                    CREATE TABLE EN_USER_SESSION (
                        SESSION_ID VARCHAR(36) NOT NULL,
                        USERID BIGINT NOT NULL,
                        USERNAME VARCHAR(100) NOT NULL,
                        ROLES VARCHAR(255),
                        REFRESH_TOKEN VARCHAR(36) NOT NULL,
                        EXPIRES_AT TIMESTAMP NOT NULL,
                        PUBLIC_KEY VARCHAR(1000) NOT NULL,
                        PRIVATE_KEY VARCHAR(4000) NOT NULL,
                        CONSTRAINT PK_USER_SESSION PRIMARY KEY (SESSION_ID)
                    )""");
            var verifier = PasswordVerifiers.fromPassword("secret");
            stmt.execute("INSERT INTO EN_USER VALUES (1, '" + firstLogin + "', '" + verifier + "', 'One', 'CUSTOMER')");
            stmt.execute("INSERT INTO EN_USER VALUES (2, '" + secondLogin + "', '" + verifier + "', 'Two', 'CUSTOMER')");
        }
        return connection;
    }

    /** The column's size; {@code -1} when the table has no such column. */
    private static int columnSize(Connection connection, String table, String column) throws SQLException {
        try (var rs = connection.getMetaData()
                .getColumns(null, null, table, column)) {
            return rs.next() ? rs.getInt("COLUMN_SIZE") : -1;
        }
    }
}
