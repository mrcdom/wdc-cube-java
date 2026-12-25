package br.com.wdc.store.scripts.sgbd;

import static br.com.wdc.framework.migration.Migration.step;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnPersistentLogin.EN_PERSISTENT_LOGIN;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUser.EN_USER;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUserSession.EN_USER_SESSION;
import static org.jooq.impl.DSL.constraint;
import static org.jooq.impl.DSL.selectOne;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.TableField;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.wdc.framework.migration.Migration;

/**
 * A session and a persistent sign-in refer to their user: {@code FK_USER_SESSION_USER} and
 * {@code FK_PERSISTENT_LOGIN_USER}, with no action on delete — the user repository removes a user's rows before the
 * user. The rows a database already holds of users no longer there are removed first: nobody signs in by them.
 */
public final class Migration0003UserForeignKeys implements Migration {

	private static final Logger LOG = LoggerFactory.getLogger(Migration0003UserForeignKeys.class);

	private final DSLContext dsl;
	private final Connection connection;

	public Migration0003UserForeignKeys(DSLContext dsl, Connection connection) {
		this.dsl = dsl;
		this.connection = connection;
	}

	@Override
	public List<Step> steps() {
		return List.of(step("step01_sessionsAndPersistentSignInsReferToTheUser", this::referToTheUser));
	}

	private void referToTheUser() throws SQLException {
		referToTheUser(EN_USER_SESSION, EN_USER_SESSION.USERID, "FK_USER_SESSION_USER");
		referToTheUser(EN_PERSISTENT_LOGIN, EN_PERSISTENT_LOGIN.USERID, "FK_PERSISTENT_LOGIN_USER");
	}

	private void referToTheUser(Table<Record> table, TableField<Record, Long> userId, String constraintName)
			throws SQLException {
		if (refersToTheUser(table.getName())) {
			return;
		}
		var orphans = dsl.deleteFrom(table)
				.whereNotExists(selectOne().from(EN_USER)
						.where(EN_USER.ID.eq(userId)))
				.execute();
		if (orphans > 0) {
			LOG.info("{}: {} rows of users no longer there removed", table.getName(), orphans);
		}
		dsl.alterTable(table)
				.add(constraint(constraintName).foreignKey(userId)
						.references(EN_USER, EN_USER.ID))
				.execute();
	}

	/** Whether the table has a foreign key to {@code EN_USER} already: one {@code DBCreate} made with the table. */
	private boolean refersToTheUser(String tableName) throws SQLException {
		var metaData = connection.getMetaData();
		// the name as the database stores it: PostgreSQL folds the DDL's names to lower case, H2 to upper case
		var stored = metaData.storesLowerCaseIdentifiers() ? tableName.toLowerCase(Locale.ROOT)
				: tableName.toUpperCase(Locale.ROOT);
		try (var keys = metaData.getImportedKeys(null, connection.getSchema(), stored)) {
			while (keys.next()) {
				if (EN_USER.getName()
						.equalsIgnoreCase(keys.getString("PKTABLE_NAME"))) {
					return true;
				}
			}
		}
		return false;
	}
}
