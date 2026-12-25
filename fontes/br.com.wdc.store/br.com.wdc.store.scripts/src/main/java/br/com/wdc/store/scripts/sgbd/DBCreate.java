package br.com.wdc.store.scripts.sgbd;

import br.com.wdc.store.domain.user.LoginKey;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.Table;
import org.jooq.conf.RenderNameCase;
import org.jooq.conf.Settings;
import org.jooq.impl.DSL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.wdc.framework.jooq.JsonDialect;
import br.com.wdc.store.scripts.codegen.GenerateJooqSchema;

/**
 * Creates the tables that are missing, using jOOQ, runs the migrations the database has not run yet
 * ({@link MigrationRunner}), and seeds the database ({@link DBReset}) when it created one or when asked to reset.
 *
 * <p>
 * The DDL statements here are the single source of truth for the schema: a table is made as it is now, and the
 * migrations bring a database made before to the same result. When changing a table: change it here, add to
 * {@link #migrations()} the migration that brings an existing database to the same result, and regenerate the jOOQ
 * classes (in persistence.impl, package {@code scheme}) with {@link GenerateJooqSchema}.
 * </p>
 * <p>
 * The migrations also run on a database made here: each step finds nothing to do, and is recorded. A database made
 * before the migration log has tables and no log: the log is made, and every migration runs on it — the first,
 * {@link Migration0001Baseline}, makes only what that database lacks of the schema the log came in with.
 * </p>
 */
public class DBCreate {

	private static final Logger LOG = LoggerFactory.getLogger(DBCreate.class);

	private Connection connection;
	private DSLContext dsl;

	boolean mustResetDb = false;
	private boolean skipReset = false;

	public DBCreate withConnection(Connection connection) {
		this.connection = connection;
		var dialect = detectDialect(connection);
		var settings = new Settings();
		if (dialect == SQLDialect.POSTGRES) {
			// the jOOQ classes come from H2 (schema "PUBLIC", names in upper case): PostgreSQL finds the tables through
			// its search_path, and keeps the DDL's names in lower case
			settings = settings.withRenderSchema(false)
					.withRenderNameCase(RenderNameCase.LOWER);
		}
		this.dsl = DSL.using(connection, dialect, settings);
		return this;
	}

	/** Detects the jOOQ SQLDialect from the JDBC connection metadata. */
	private static SQLDialect detectDialect(Connection connection) {
		try {
			String url = connection.getMetaData().getURL();
			if (url != null) {
				if (url.startsWith("jdbc:postgresql:") || url.startsWith("jdbc:pgsql:")) {
					return SQLDialect.POSTGRES;
				}
			}
		} catch (Exception ignored) {
			// fall through to default
		}
		return SQLDialect.H2;
	}

	public DBCreate withReset() {
		this.mustResetDb = true;
		return this;
	}

	public DBCreate withSkipReset() {
		this.skipReset = true;
		return this;
	}

	/** The migrations, in the order they run. */
	public List<Migration> migrations() {
		return List.of(
				new Migration0001Baseline(dsl, connection),
				new Migration0002SessionWithoutKeyPair(dsl),
				new Migration0003UserForeignKeys(dsl, connection),
				new Migration0004LoginKeyWidth(dsl),
				new Migration0005NonceWidth(dsl));
	}

	public DBCreate run() throws SQLException {
		JsonDialect.of(this.dsl.dialect()).initialize(this.connection);

		var existingTables = loadExistingTables();

		if (!existingTables.contains("EN_MIGRATION_LOG")) {
			if (existingTables.contains("EN_USER")) {
				LOG.info("A database made before the migration log: every migration runs on it, from the baseline");
			}
			createTableMigrationLog();
		}

		if (!existingTables.contains("EN_USER")) {
			createTableUser();
			this.mustResetDb = true;
		}

		if (!existingTables.contains("EN_PRODUCT")) {
			createTableProduct();
			this.mustResetDb = true;
		}

		if (!existingTables.contains("EN_PURCHASE")) {
			createTablePurchase();
			this.mustResetDb = true;
		}

		if (!existingTables.contains("EN_PURCHASEITEM")) {
			createTablePurchaseItem();
			this.mustResetDb = true;
		}

		if (!existingTables.contains("EN_LOGIN_FAILURE")) {
			createTableLoginFailure();
		}

		if (!existingTables.contains("EN_USER_SESSION")) {
			createTableUserSession();
		}

		if (!existingTables.contains("EN_AUTH_NONCE")) {
			createTableAuthNonce();
		}

		if (!existingTables.contains("EN_PERSISTENT_LOGIN")) {
			createTablePersistentLogin();
		}

		new MigrationRunner(connection, dsl).run(migrations());

		// the seed comes after the migrations: it already writes in the current format
		if (this.mustResetDb && !this.skipReset) {
			DBReset.run(this.connection, this.dsl.dialect());
		}

		return this;
	}

	/**
	 * The tables the database already has. On PostgreSQL only those of the current schema count: the same database
	 * may hold the tables in another schema too.
	 */
	private Set<String> loadExistingTables() throws SQLException {
		var meta = dsl.meta();
		var tables = dsl.dialect().family() == SQLDialect.POSTGRES
				? meta.getSchemas(this.connection.getSchema()).stream()
						.flatMap(schema -> schema.getTables().stream())
				: meta.getTables().stream();
		return tables.map(Table::getName)
				.map(String::toUpperCase)
				.collect(Collectors.toSet());
	}

	// -- DDL definitions (source of truth) --

	/**
	 * The migration steps the database has run ({@link MigrationRunner}): each under its migration's name, once, and
	 * when (UTC). {@code IF NOT EXISTS}: two instances may start together on a database made before it.
	 */
	private void createTableMigrationLog() {
		dsl.execute("""
				CREATE TABLE IF NOT EXISTS EN_MIGRATION_LOG (
				    ID BIGINT NOT NULL,
				    SCRIPT_NAME VARCHAR(255) NOT NULL,
				    STEP_NAME VARCHAR(255) NOT NULL,
				    EXECUTED_AT TIMESTAMP NOT NULL,
				    CONSTRAINT PK_MIGRATION_LOG PRIMARY KEY (ID),
				    CONSTRAINT UK_MIGRATION_LOG_STEP UNIQUE (SCRIPT_NAME, STEP_NAME)
				)""");
		dsl.execute("CREATE SEQUENCE IF NOT EXISTS SQ_MIGRATION_LOG START WITH 1 INCREMENT BY 1");
	}

	private void createTableUser() {
		dsl.execute("""
				CREATE TABLE EN_USER (
				    ID BIGINT NOT NULL,
				    USERNAME VARCHAR(255) NOT NULL,
				    USERNAME_KEY VARCHAR(%d) NOT NULL,
				    PASSWORD VARCHAR(255) NOT NULL,
				    NAME VARCHAR(255) NOT NULL,
				    ROLES VARCHAR(255) DEFAULT 'CUSTOMER',
				    CONSTRAINT PK_USER PRIMARY KEY (ID),
				    CONSTRAINT UK_USER_LOGIN UNIQUE (USERNAME_KEY)
				)""".formatted(LoginKey.COLUMN_WIDTH));
		dsl.execute("CREATE SEQUENCE SQ_USER START WITH 1 INCREMENT BY 1");
		// Support the NAME_A_TO_Z and LOGIN_A_TO_Z orderings of UserCriteria.
		dsl.execute("CREATE INDEX IX_USER_NAME ON EN_USER (NAME)");
		dsl.execute("CREATE INDEX IX_USER_USERNAME ON EN_USER (USERNAME)");
	}

	/** The failed sign-ins of each login ({@code LoginThrottle}): the count in a row and the last one, in UTC. */
	private void createTableLoginFailure() {
		dsl.execute("""
				CREATE TABLE EN_LOGIN_FAILURE (
				    USERNAME VARCHAR(%d) NOT NULL,
				    FAILURES INT NOT NULL,
				    LAST_FAILURE TIMESTAMP NOT NULL,
				    CONSTRAINT PK_LOGIN_FAILURE PRIMARY KEY (USERNAME)
				)""".formatted(LoginKey.MAX_LENGTH));
		dsl.execute("CREATE INDEX IX_LOGIN_FAILURE_LAST ON EN_LOGIN_FAILURE (LAST_FAILURE)");
	}

	/**
	 * The users' sessions ({@code AccessContextCache}): who, with which roles, the refresh token, and when the access
	 * token expires (UTC). A session refers to its user, with no action on delete: the user repository ends a user's
	 * sessions before it deletes the user.
	 */
	private void createTableUserSession() {
		dsl.execute("""
				CREATE TABLE EN_USER_SESSION (
				    SESSION_ID VARCHAR(36) NOT NULL,
				    USERID BIGINT NOT NULL,
				    USERNAME VARCHAR(255) NOT NULL,
				    ROLES VARCHAR(255),
				    REFRESH_TOKEN VARCHAR(36) NOT NULL,
				    EXPIRES_AT TIMESTAMP NOT NULL,
				    CONSTRAINT PK_USER_SESSION PRIMARY KEY (SESSION_ID),
				    CONSTRAINT UK_USER_SESSION_REFRESH UNIQUE (REFRESH_TOKEN),
				    CONSTRAINT FK_USER_SESSION_USER FOREIGN KEY (USERID) REFERENCES EN_USER(ID)
				)""");
		dsl.execute("CREATE INDEX IX_USER_SESSION_EXPIRES ON EN_USER_SESSION (EXPIRES_AT)");
		// a user's sessions are ended by it
		dsl.execute("CREATE INDEX IX_USER_SESSION_USER ON EN_USER_SESSION (USERID)");
	}

	/** The nonces of the sign-in challenges in flight ({@code NonceStore}): for whom, and until when (UTC). */
	private void createTableAuthNonce() {
		dsl.execute("""
				CREATE TABLE EN_AUTH_NONCE (
				    NONCE VARCHAR(64) NOT NULL,
				    USERNAME VARCHAR(%d) NOT NULL,
				    EXPIRES_AT TIMESTAMP NOT NULL,
				    CONSTRAINT PK_AUTH_NONCE PRIMARY KEY (NONCE)
				)""".formatted(LoginKey.MAX_LENGTH));
		dsl.execute("CREATE INDEX IX_AUTH_NONCE_EXPIRES ON EN_AUTH_NONCE (EXPIRES_AT)");
	}

	/**
	 * The persistent sign-ins ({@code PersistentLogins}): what lets a client sign the user in again on its next run. Each
	 * is a random token the server knows only by its SHA-256 ({@code TOKEN_HASH}, Base64); the row says whose it is,
	 * what the user was when it was given ({@code STAMP}, which never leaves the server) and until when it is good
	 * (UTC). It refers to its user, as a session does: a user's rows go when the user changes, and before the user is
	 * deleted.
	 */
	private void createTablePersistentLogin() {
		dsl.execute("""
				CREATE TABLE EN_PERSISTENT_LOGIN (
				    TOKEN_HASH VARCHAR(64) NOT NULL,
				    USERID BIGINT NOT NULL,
				    STAMP VARCHAR(64) NOT NULL,
				    EXPIRES_AT TIMESTAMP NOT NULL,
				    CONSTRAINT PK_PERSISTENT_LOGIN PRIMARY KEY (TOKEN_HASH),
				    CONSTRAINT FK_PERSISTENT_LOGIN_USER FOREIGN KEY (USERID) REFERENCES EN_USER(ID)
				)""");
		dsl.execute("CREATE INDEX IX_PERSISTENT_LOGIN_USER ON EN_PERSISTENT_LOGIN (USERID)");
		dsl.execute("CREATE INDEX IX_PERSISTENT_LOGIN_EXPIRES ON EN_PERSISTENT_LOGIN (EXPIRES_AT)");
	}

	private void createTableProduct() {
		boolean isPostgres = dsl.dialect() == SQLDialect.POSTGRES;
		// the name as written, on both databases: a comparison or an order of names is the same on H2 and PostgreSQL;
		// a search that ignores case says so (ilike, containing)
		String nameType  = isPostgres ? "TEXT"  : "VARCHAR(1000000)";
		String imageType = isPostgres ? "BYTEA" : "VARBINARY(1000000)";
		String descType  = isPostgres ? "TEXT"  : "VARCHAR(1000000)";
		dsl.execute("""
				CREATE TABLE EN_PRODUCT (
				    ID BIGINT NOT NULL,
				    NAME %s NOT NULL,
				    PRICE NUMERIC(20,2) NOT NULL,
				    DESCRIPTION %s NOT NULL,
				    IMAGE %s,
				    CONSTRAINT PK_PRODUCT PRIMARY KEY (ID)
				)""".formatted(nameType, descType, imageType));
		dsl.execute("CREATE SEQUENCE SQ_PRODUCT START WITH 1 INCREMENT BY 1");
		// Support NAME_A_TO_Z, CHEAPEST_FIRST and MOST_EXPENSIVE_FIRST of ProductCriteria.
		dsl.execute("CREATE INDEX IX_PRODUCT_NAME ON EN_PRODUCT (NAME)");
		dsl.execute("CREATE INDEX IX_PRODUCT_PRICE ON EN_PRODUCT (PRICE)");
	}

	private void createTablePurchase() {
		dsl.execute("""
				CREATE TABLE EN_PURCHASE (
				    ID BIGINT NOT NULL,
				    USERID BIGINT NOT NULL,
				    BUYDATE TIMESTAMP NOT NULL,
				    CHECKOUT_ID VARCHAR(64),
				    CONSTRAINT PK_PURCHASE PRIMARY KEY (ID),
				    CONSTRAINT FK_PURCHASE_USER FOREIGN KEY (USERID) REFERENCES EN_USER(ID),
				    CONSTRAINT UK_PURCHASE_CHECKOUT UNIQUE (USERID, CHECKOUT_ID)
				)""");
		dsl.execute("CREATE SEQUENCE SQ_PURCHASE START WITH 1 INCREMENT BY 1");
		// Supports MOST_RECENT_PURCHASE_FIRST and EARLIEST_PURCHASE_FIRST of PurchaseCriteria.
		dsl.execute("CREATE INDEX IX_PURCHASE_BUYDATE ON EN_PURCHASE (BUYDATE)");
		// each foreign key has its index: PostgreSQL does not make one (H2 does)
		dsl.execute("CREATE INDEX IX_PURCHASE_USER ON EN_PURCHASE (USERID)");
	}

	private void createTablePurchaseItem() {
		dsl.execute("""
				CREATE TABLE EN_PURCHASEITEM (
				    ID BIGINT NOT NULL,
				    PURCHASEID BIGINT NOT NULL,
				    PRODUCTID BIGINT NOT NULL,
				    AMOUNT INT NOT NULL,
				    PRICE NUMERIC(20,2) NOT NULL,
				    CONSTRAINT PK_PURCHASEITEM PRIMARY KEY (ID),
				    CONSTRAINT FK_PURCHASEITEM_PRODUCT FOREIGN KEY (PRODUCTID) REFERENCES EN_PRODUCT(ID),
				    CONSTRAINT FK_PURCHASEITEM_PURCHASE FOREIGN KEY (PURCHASEID) REFERENCES EN_PURCHASE(ID)
				)""");
		dsl.execute("CREATE SEQUENCE SQ_PURCHASEITEM START WITH 1 INCREMENT BY 1");
		// Support MOST_EXPENSIVE_FIRST and LARGEST_QUANTITY_FIRST of PurchaseItemCriteria.
		dsl.execute("CREATE INDEX IX_PURCHASEITEM_PRICE ON EN_PURCHASEITEM (PRICE)");
		dsl.execute("CREATE INDEX IX_PURCHASEITEM_AMOUNT ON EN_PURCHASEITEM (AMOUNT)");
		// the items of a purchase are read by it; a product's items, when the product is deleted
		dsl.execute("CREATE INDEX IX_PURCHASEITEM_PURCHASE ON EN_PURCHASEITEM (PURCHASEID)");
		dsl.execute("CREATE INDEX IX_PURCHASEITEM_PRODUCT ON EN_PURCHASEITEM (PRODUCTID)");
	}
}
