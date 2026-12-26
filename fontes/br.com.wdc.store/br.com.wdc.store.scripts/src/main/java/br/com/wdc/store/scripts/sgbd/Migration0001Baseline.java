package br.com.wdc.store.scripts.sgbd;

import static br.com.wdc.framework.migration.Migration.step;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.SQLDialect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.wdc.framework.api.security.PasswordVerifiers;
import br.com.wdc.framework.api.security.ScramVerifier;
import br.com.wdc.framework.migration.Migration;
import br.com.wdc.framework.domain.security.LoginKey;
import br.com.wdc.store.persistence.impl.repository.UserRepositoryImpl;

/**
 * The baseline: the schema as it was when the migration log came in. A database made before the log may be of any
 * earlier version, so its one step looks at each change that schema holds and makes only those the database lacks — a
 * database that already has them all is only recorded. On a database {@link DBCreate} has just made it finds nothing
 * to do.
 */
public final class Migration0001Baseline implements Migration {

	private static final Logger LOG = LoggerFactory.getLogger(Migration0001Baseline.class);

	/**
	 * The MD5 digest a database from before the SCRAM sign-in stored: the digest as a signed number in base 36
	 * ({@link br.com.wdc.framework.api.security.PasswordUtil#hashPassword}).
	 */
	private static final Pattern LEGACY_DIGEST = Pattern.compile("-?[0-9a-z]{1,25}");

	private final DSLContext dsl;
	private final Connection connection;

	public Migration0001Baseline(DSLContext dsl, Connection connection) {
		this.dsl = dsl;
		this.connection = connection;
	}

	@Override
	public List<Step> steps() {
		return List.of(step("step01_schemaWhenTheLogCameIn", this::schemaWhenTheLogCameIn));
	}

	private void schemaWhenTheLogCameIn() throws SQLException {
		upgradePasswordsToVerifiers();
		upgradeLoginKeys();
		productNameAsWritten();
		indexForeignKeys();
		widenSessionLogin();
		purchaseCheckoutId();
		// a user written without roles is a customer
		dsl.execute("ALTER TABLE EN_USER ALTER COLUMN ROLES SET DEFAULT 'CUSTOMER'");
	}

	/**
	 * A database from before the SCRAM sign-in stores each password as its MD5 digest (base 36) in a {@code CHAR(32)}:
	 * the column is widened to hold a verifier, and each digest becomes the verifier of the same password
	 * ({@link PasswordVerifiers#fromDigest}) — the conversion needs no password, and every user keeps signing in with
	 * the same one.
	 */
	private void upgradePasswordsToVerifiers() {
		if (passwordColumnTooNarrow()) {
			dsl.execute("ALTER TABLE EN_USER ALTER COLUMN PASSWORD SET DATA TYPE VARCHAR(255)");
		}
		var digests = dsl.fetch("SELECT ID, PASSWORD FROM EN_USER WHERE PASSWORD NOT LIKE ?",
				ScramVerifier.MECHANISM + "$%");
		for (var row : digests) {
			var stored = row.get(1, String.class);
			if (stored == null || stored.isBlank() || ScramVerifier.parse(stored) != null) {
				continue;
			}
			if (!LEGACY_DIGEST.matcher(stored.trim())
					.matches()) {
				// neither a verifier nor a digest: no password converts to it, and the start goes on without it
				LOG.warn("EN_USER {}: the stored password is neither a verifier nor an MD5 digest; left as it is",
						row.get(0, Long.class));
				continue;
			}
			dsl.execute("UPDATE EN_USER SET PASSWORD = ? WHERE ID = ?", PasswordVerifiers.fromDigest(stored.trim()),
					row.get(0, Long.class));
		}
	}

	/**
	 * A login is unique whatever its case and surrounding spaces: {@code USERNAME_KEY} holds it trimmed and in lower
	 * case ({@link LoginKey#of}), worked out here rather than by the database — whose {@code LOWER} and
	 * {@code TRIM} differ between H2 and PostgreSQL — under a unique constraint. A database without the column gets it
	 * filled from its logins; if two of them are the same login, nothing is changed and the start stops, naming them:
	 * which one keeps the login is for whoever runs the database to decide.
	 */
	private void upgradeLoginKeys() {
		if (column("EN_USER", "USERNAME_KEY") != null) {
			return;
		}
		var keys = new LinkedHashMap<Long, String>();
		var byKey = new HashMap<String, List<String>>();
		for (var row : dsl.fetch("SELECT ID, USERNAME FROM EN_USER")) {
			var userName = row.get(1, String.class);
			var key = LoginKey.of(userName);
			keys.put(row.get(0, Long.class), key);
			byKey.computeIfAbsent(key, k -> new ArrayList<>())
					.add(userName);
		}
		var clashes = byKey.values()
				.stream()
				.filter(logins -> logins.size() > 1)
				.toList();
		if (!clashes.isEmpty()) {
			throw new IllegalStateException("EN_USER has logins that are the same login whatever the case: " + clashes
					+ ". Rename all but one of each, then start again; nothing was changed.");
		}
		dsl.execute("ALTER TABLE EN_USER ADD COLUMN USERNAME_KEY VARCHAR(255)");
		keys.forEach((id, key) -> dsl.execute("UPDATE EN_USER SET USERNAME_KEY = ? WHERE ID = ?", key, id));
		dsl.execute("ALTER TABLE EN_USER ALTER COLUMN USERNAME_KEY SET NOT NULL");
		dsl.execute("ALTER TABLE EN_USER ADD CONSTRAINT UK_USER_LOGIN UNIQUE (USERNAME_KEY)");
		LOG.info("EN_USER: logins made unique whatever the case ({} users)", keys.size());
	}

	/**
	 * A product's name is compared as written: an H2 database from before kept it {@code VARCHAR_IGNORECASE}, where
	 * {@code name = 'wilson ball'} found "Wilson Ball" — PostgreSQL's {@code TEXT} does not.
	 */
	private void productNameAsWritten() {
		if (dsl.dialect() == SQLDialect.POSTGRES) {
			return; // TEXT was always compared as written
		}
		// the type as the database names it: jOOQ's metadata reads VARCHAR_IGNORECASE as a plain VARCHAR
		String typeName;
		try (var rs = connection.getMetaData()
				.getColumns(null, null, "EN_PRODUCT", "NAME")) {
			typeName = rs.next() ? rs.getString("TYPE_NAME") : null;
		} catch (SQLException e) {
			throw new IllegalStateException("Reading the type of EN_PRODUCT.NAME", e);
		}
		if (typeName != null && typeName.toUpperCase(Locale.ROOT)
				.contains("IGNORECASE")) {
			dsl.execute("ALTER TABLE EN_PRODUCT ALTER COLUMN NAME SET DATA TYPE VARCHAR(1000000)");
			LOG.info("EN_PRODUCT.NAME: compared as written");
		}
	}

	/**
	 * An index on each foreign key, and on the user of a session: what a row's related rows are read by — the items of
	 * a purchase, the purchases of a user, the sessions ended when the user changes. H2 makes one for each foreign key
	 * on its own; PostgreSQL does not.
	 */
	private void indexForeignKeys() {
		dsl.execute("CREATE INDEX IF NOT EXISTS IX_PURCHASE_USER ON EN_PURCHASE (USERID)");
		dsl.execute("CREATE INDEX IF NOT EXISTS IX_USER_SESSION_USER ON EN_USER_SESSION (USERID)");
		dsl.execute("CREATE INDEX IF NOT EXISTS IX_PURCHASEITEM_PURCHASE ON EN_PURCHASEITEM (PURCHASEID)");
		dsl.execute("CREATE INDEX IF NOT EXISTS IX_PURCHASEITEM_PRODUCT ON EN_PURCHASEITEM (PRODUCTID)");
	}

	/** A session's login is as wide as the user's: a database from before held 100 characters. */
	private void widenSessionLogin() {
		var userName = column("EN_USER_SESSION", "USERNAME");
		if (userName != null && userName.getDataType()
				.hasLength() && userName.getDataType()
						.length() < 255) {
			dsl.execute("ALTER TABLE EN_USER_SESSION ALTER COLUMN USERNAME SET DATA TYPE VARCHAR(255)");
		}
	}

	/**
	 * A purchase keeps the id of the checkout that made it, unique per user: a checkout sent again, when the client did
	 * not get the answer of the first, finds the purchase it made. A database without the column gets it; its purchases
	 * keep none.
	 */
	private void purchaseCheckoutId() {
		if (column("EN_PURCHASE", "CHECKOUT_ID") == null) {
			dsl.execute("ALTER TABLE EN_PURCHASE ADD COLUMN CHECKOUT_ID VARCHAR(64)");
			dsl.execute("ALTER TABLE EN_PURCHASE ADD CONSTRAINT UK_PURCHASE_CHECKOUT UNIQUE (USERID, CHECKOUT_ID)");
			LOG.info("EN_PURCHASE: CHECKOUT_ID added");
		}
	}

	/** The column of the table as the database has it now; {@code null} when there is no such column. */
	private Field<?> column(String tableName, String columnName) {
		var table = dsl.meta()
				.getTables()
				.stream()
				.filter(t -> tableName.equalsIgnoreCase(t.getName()))
				.findFirst()
				.orElseThrow();
		for (var field : table.fields()) {
			if (columnName.equalsIgnoreCase(field.getName())) {
				return field;
			}
		}
		return null;
	}

	/** Whether {@code EN_USER.PASSWORD} is still the old fixed-width column, or narrower than a verifier needs. */
	private boolean passwordColumnTooNarrow() {
		var password = column("EN_USER", "PASSWORD");
		if (password == null) {
			throw new IllegalStateException("EN_USER has no PASSWORD column");
		}
		var type = password.getDataType();
		var typeName = type.getTypeName()
				.toLowerCase(Locale.ROOT);
		boolean varying = typeName.contains("varying") || typeName.contains("varchar");
		return !varying || (type.hasLength() && type.length() < 255);
	}
}
