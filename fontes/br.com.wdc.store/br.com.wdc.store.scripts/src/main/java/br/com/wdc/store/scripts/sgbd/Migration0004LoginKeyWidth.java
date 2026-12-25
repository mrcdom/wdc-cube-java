package br.com.wdc.store.scripts.sgbd;

import br.com.wdc.store.domain.user.LoginKey;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUser.EN_USER;
import br.com.wdc.store.domain.user.LoginKey;
import static br.com.wdc.store.scripts.sgbd.Migration.step;

import br.com.wdc.store.domain.user.LoginKey;
import java.util.List;

import br.com.wdc.store.domain.user.LoginKey;
import org.jooq.DSLContext;
import br.com.wdc.store.domain.user.LoginKey;
import org.jooq.impl.SQLDataType;

/**
 * The login's key is twice as wide as the login ({@code EN_USER.USERNAME_KEY}, 510): lower case can be longer than
 * the text it comes from ({@code İ} becomes two characters), and never more than twice as long. A database from before
 * had the login's own width, 255, and refused a long login whose key came out longer.
 */
public final class Migration0004LoginKeyWidth implements Migration {

	/** The width of {@code EN_USER.USERNAME_KEY}: twice the login's. */
	public static final int LOGIN_KEY_WIDTH = LoginKey.COLUMN_WIDTH;

	private final DSLContext dsl;

	public Migration0004LoginKeyWidth(DSLContext dsl) {
		this.dsl = dsl;
	}

	@Override
	public List<Step> steps() {
		return List.of(step("step01_widenTheLoginKey", this::widenTheLoginKey));
	}

	private void widenTheLoginKey() {
		dsl.alterTable(EN_USER)
				.alterColumn(EN_USER.USERNAME_KEY)
				.set(SQLDataType.VARCHAR(LOGIN_KEY_WIDTH)
						.nullable(false))
				.execute();
	}
}
