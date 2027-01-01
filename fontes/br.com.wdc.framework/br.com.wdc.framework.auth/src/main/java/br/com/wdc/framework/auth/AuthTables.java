package br.com.wdc.framework.auth;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.unquotedName;

import java.time.LocalDateTime;
import java.util.List;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import br.com.wdc.framework.domain.security.LoginKey;
import br.com.wdc.framework.jooq.Zoneless;
import br.com.wdc.framework.migration.Migration;

/**
 * The four tables of the sign-in and the sessions, and the migration that makes them ({@link #migration}):
 * <ul>
 * <li>{@code <prefix>USER_SESSION}: the sessions, who, with which roles, the refresh token, and when the access token
 * expires;</li>
 * <li>{@code <prefix>AUTH_NONCE}: the challenges of the sign-ins in flight;</li>
 * <li>{@code <prefix>LOGIN_FAILURE}: the failed sign-ins of each login, for the per-account wait;</li>
 * <li>{@code <prefix>PERSISTENT_LOGIN}: the persistent sign-ins, each only by the SHA-256 of its token.</li>
 * </ul>
 * A session and a persistent sign-in refer to their user, in the application's users table ({@code usersTable},
 * {@code usersId}), with no action on delete: the application ends a user's sessions before it deletes the user.
 * <p>
 * The names are unquoted: each database folds them as its DDL does (PostgreSQL to lower case, H2 to upper case). The
 * constraints and indexes are named after the table without the prefix {@code EN_}, which is the default
 * ({@link #DEFAULT}): {@code PK_USER_SESSION}, {@code IX_AUTH_NONCE_EXPIRES}; another prefix stays in their names.
 * A prefix is never empty: its constraints would take the default's names, which a database holds for its whole schema.
 * </p>
 */
public final class AuthTables {

    /** The prefix {@code EN_}, and the users in {@code EN_USER(ID)}. */
    public static final AuthTables DEFAULT = new AuthTables("EN_", "EN_USER", "ID");

    private final String prefix;
    private final String usersTable;
    private final String usersId;

    /** The sessions. */
    public final UserSession userSession;
    /** The challenges in flight. */
    public final AuthNonce authNonce;
    /** The failed sign-ins of each login. */
    public final LoginFailure loginFailure;
    /** The persistent sign-ins. */
    public final PersistentLogin persistentLogin;

    /**
     * @param prefix     what each table's name starts with: letters, digits and {@code _}, not empty
     * @param usersTable the application's users table, which a session and a persistent sign-in refer to
     * @param usersId    its key column
     */
    public AuthTables(String prefix, String usersTable, String usersId) {
        this.prefix = requireName(prefix);
        this.usersTable = requireName(usersTable);
        this.usersId = requireName(usersId);
        this.userSession = new UserSession(prefix + "USER_SESSION");
        this.authNonce = new AuthNonce(prefix + "AUTH_NONCE");
        this.loginFailure = new LoginFailure(prefix + "LOGIN_FAILURE");
        this.persistentLogin = new PersistentLogin(prefix + "PERSISTENT_LOGIN");
    }

    /** Tables with this prefix, the users in {@code EN_USER(ID)}. */
    public static AuthTables prefixed(String prefix) {
        return new AuthTables(prefix, "EN_USER", "ID");
    }

    /** These tables, the users in {@code usersTable(usersId)}. */
    public AuthTables withUsers(String usersTable, String usersId) {
        return new AuthTables(this.prefix, usersTable, usersId);
    }

    public String prefix() {
        return this.prefix;
    }

    /**
     * Makes what is missing of the four tables, a step per table, recorded as {@code AuthTables.step0n_…}: on a database
     * that has them already each step finds them there and is only recorded. An application lists it in its migrations
     * after the step that makes its users table, and before any step of its own that changes these tables.
     */
    public Migration migration(DSLContext dsl) {
        return new Migration() {
            @Override
            public String name() {
                // a prefix of its own is a migration of its own: two prefixes in one database each make their tables
                return prefix.equals(DEFAULT.prefix) ? "AuthTables" : "AuthTables_" + prefix;
            }

            @Override
            public List<Step> steps() {
                return List.of(
                        Migration.step("step01_loginFailure", () -> createLoginFailure(dsl)),
                        Migration.step("step02_userSession", () -> createUserSession(dsl)),
                        Migration.step("step03_authNonce", () -> createAuthNonce(dsl)),
                        Migration.step("step04_persistentLogin", () -> createPersistentLogin(dsl)));
            }
        };
    }

    // :: The tables

    /** {@code <prefix>USER_SESSION}. */
    public static final class UserSession {
        public final Table<Record> table;
        public final Field<String> sessionId = field(unquotedName("SESSION_ID"), SQLDataType.VARCHAR(36));
        public final Field<Long> userId = field(unquotedName("USERID"), SQLDataType.BIGINT);
        public final Field<String> userName = field(unquotedName("USERNAME"), SQLDataType.VARCHAR(255));
        public final Field<String> roles = field(unquotedName("ROLES"), SQLDataType.VARCHAR(255));
        public final Field<String> refreshToken = field(unquotedName("REFRESH_TOKEN"), SQLDataType.VARCHAR(36));
        public final Field<LocalDateTime> expiresAt = field(unquotedName("EXPIRES_AT"), Zoneless.WALL_CLOCK);

        UserSession(String name) {
            this.table = DSL.table(unquotedName(name));
        }
    }

    /** {@code <prefix>AUTH_NONCE}. */
    public static final class AuthNonce {
        public final Table<Record> table;
        public final Field<String> nonce = field(unquotedName("NONCE"), SQLDataType.VARCHAR(NONCE_WIDTH));
        public final Field<String> userName = field(unquotedName("USERNAME"), SQLDataType.VARCHAR(LoginKey.MAX_LENGTH));
        public final Field<LocalDateTime> expiresAt = field(unquotedName("EXPIRES_AT"), Zoneless.WALL_CLOCK);

        AuthNonce(String name) {
            this.table = DSL.table(unquotedName(name));
        }
    }

    /** {@code <prefix>LOGIN_FAILURE}. */
    public static final class LoginFailure {
        public final Table<Record> table;
        public final Field<String> userName = field(unquotedName("USERNAME"), SQLDataType.VARCHAR(LoginKey.MAX_LENGTH));
        public final Field<Integer> failures = field(unquotedName("FAILURES"), SQLDataType.INTEGER);
        public final Field<LocalDateTime> lastFailure = field(unquotedName("LAST_FAILURE"), Zoneless.WALL_CLOCK);
        /**
         * {@link #userName} named with its table: the key of an {@code INSERT … ON CONFLICT}, which H2 writes as a
         * {@code MERGE} whose condition must tell the table's column from the row's.
         */
        public final Field<String> key;

        LoginFailure(String name) {
            this.table = DSL.table(unquotedName(name));
            this.key = field(unquotedName(name, "USERNAME"), SQLDataType.VARCHAR(LoginKey.MAX_LENGTH));
        }
    }

    /** {@code <prefix>PERSISTENT_LOGIN}. */
    public static final class PersistentLogin {
        public final Table<Record> table;
        public final Field<String> tokenHash = field(unquotedName("TOKEN_HASH"), SQLDataType.VARCHAR(64));
        public final Field<Long> userId = field(unquotedName("USERID"), SQLDataType.BIGINT);
        public final Field<String> stamp = field(unquotedName("STAMP"), SQLDataType.VARCHAR(64));
        public final Field<LocalDateTime> expiresAt = field(unquotedName("EXPIRES_AT"), Zoneless.WALL_CLOCK);

        PersistentLogin(String name) {
            this.table = DSL.table(unquotedName(name));
        }
    }

    /**
     * The width of a challenge's nonce: 24 random bytes in Base64 URL are 32 characters, and the column leaves room for
     * a longer one.
     */
    public static final int NONCE_WIDTH = 64;

    // :: Internals

    /** What a constraint's or an index's name carries of the table: the default prefix adds nothing. */
    private String stem(String table) {
        var name = this.prefix + table;
        return name.startsWith("EN_") ? name.substring(3) : name;
    }

    private void createLoginFailure(DSLContext dsl) {
        var name = this.prefix + "LOGIN_FAILURE";
        var stem = stem("LOGIN_FAILURE");
        dsl.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    USERNAME VARCHAR(%d) NOT NULL,
                    FAILURES INT NOT NULL,
                    LAST_FAILURE TIMESTAMP NOT NULL,
                    CONSTRAINT PK_%s PRIMARY KEY (USERNAME)
                )""".formatted(name, LoginKey.MAX_LENGTH, stem));
        dsl.execute("CREATE INDEX IF NOT EXISTS IX_%s_LAST ON %s (LAST_FAILURE)".formatted(stem, name));
    }

    private void createUserSession(DSLContext dsl) {
        var name = this.prefix + "USER_SESSION";
        var stem = stem("USER_SESSION");
        dsl.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    SESSION_ID VARCHAR(36) NOT NULL,
                    USERID BIGINT NOT NULL,
                    USERNAME VARCHAR(255) NOT NULL,
                    ROLES VARCHAR(255),
                    REFRESH_TOKEN VARCHAR(36) NOT NULL,
                    EXPIRES_AT TIMESTAMP NOT NULL,
                    CONSTRAINT PK_%s PRIMARY KEY (SESSION_ID),
                    CONSTRAINT UK_%s_REFRESH UNIQUE (REFRESH_TOKEN),
                    CONSTRAINT FK_%s_USER FOREIGN KEY (USERID) REFERENCES %s(%s)
                )""".formatted(name, stem, stem, stem, this.usersTable, this.usersId));
        dsl.execute("CREATE INDEX IF NOT EXISTS IX_%s_EXPIRES ON %s (EXPIRES_AT)".formatted(stem, name));
        // a user's sessions are ended by it
        dsl.execute("CREATE INDEX IF NOT EXISTS IX_%s_USER ON %s (USERID)".formatted(stem, name));
    }

    private void createAuthNonce(DSLContext dsl) {
        var name = this.prefix + "AUTH_NONCE";
        var stem = stem("AUTH_NONCE");
        dsl.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    NONCE VARCHAR(%d) NOT NULL,
                    USERNAME VARCHAR(%d) NOT NULL,
                    EXPIRES_AT TIMESTAMP NOT NULL,
                    CONSTRAINT PK_%s PRIMARY KEY (NONCE)
                )""".formatted(name, NONCE_WIDTH, LoginKey.MAX_LENGTH, stem));
        dsl.execute("CREATE INDEX IF NOT EXISTS IX_%s_EXPIRES ON %s (EXPIRES_AT)".formatted(stem, name));
    }

    private void createPersistentLogin(DSLContext dsl) {
        var name = this.prefix + "PERSISTENT_LOGIN";
        var stem = stem("PERSISTENT_LOGIN");
        dsl.execute("""
                CREATE TABLE IF NOT EXISTS %s (
                    TOKEN_HASH VARCHAR(64) NOT NULL,
                    USERID BIGINT NOT NULL,
                    STAMP VARCHAR(64) NOT NULL,
                    EXPIRES_AT TIMESTAMP NOT NULL,
                    CONSTRAINT PK_%s PRIMARY KEY (TOKEN_HASH),
                    CONSTRAINT FK_%s_USER FOREIGN KEY (USERID) REFERENCES %s(%s)
                )""".formatted(name, stem, stem, this.usersTable, this.usersId));
        dsl.execute("CREATE INDEX IF NOT EXISTS IX_%s_USER ON %s (USERID)".formatted(stem, name));
        dsl.execute("CREATE INDEX IF NOT EXISTS IX_%s_EXPIRES ON %s (EXPIRES_AT)".formatted(stem, name));
    }

    private static String requireName(String name) {
        if (name == null || !name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("A name of the auth tables is letters, digits and _: " + name);
        }
        return name;
    }
}
