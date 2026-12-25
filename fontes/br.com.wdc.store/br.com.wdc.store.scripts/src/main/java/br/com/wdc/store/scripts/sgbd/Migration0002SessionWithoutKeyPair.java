package br.com.wdc.store.scripts.sgbd;

import static br.com.wdc.framework.migration.Migration.step;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUserSession.EN_USER_SESSION;
import static org.jooq.impl.DSL.unquotedName;

import java.util.List;

import org.jooq.DSLContext;

import br.com.wdc.framework.migration.Migration;

/**
 * A session holds no key pair: a database from before kept an RSA pair per session ({@code PUBLIC_KEY}, and
 * {@code PRIVATE_KEY} encrypted under the JWT secret) that nothing read. The columns are dropped where they are; the
 * sessions stay, and their clients go on signed in.
 */
public final class Migration0002SessionWithoutKeyPair implements Migration {

	private final DSLContext dsl;

	public Migration0002SessionWithoutKeyPair(DSLContext dsl) {
		this.dsl = dsl;
	}

	@Override
	public List<Step> steps() {
		return List.of(step("step01_dropTheSessionKeyPair", this::dropTheSessionKeyPair));
	}

	private void dropTheSessionKeyPair() {
		// unquoted: the jOOQ classes no longer name these columns, and each database folds the names as its DDL did
		for (var columnName : List.of("PUBLIC_KEY", "PRIVATE_KEY")) {
			dsl.alterTable(EN_USER_SESSION)
					.dropColumnIfExists(unquotedName(columnName))
					.execute();
		}
	}
}
