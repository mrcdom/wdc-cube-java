package br.com.wdc.store.scripts.sgbd;

import static br.com.wdc.framework.migration.Migration.step;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnAuthNonce.EN_AUTH_NONCE;

import java.util.List;

import org.jooq.DSLContext;
import org.jooq.impl.SQLDataType;

import br.com.wdc.framework.migration.Migration;

/**
 * A sign-in challenge's nonce is 64 wide ({@code EN_AUTH_NONCE.NONCE}): it is 24 random bytes in Base64 URL, 32
 * characters, with room to grow. A database from before had a UUID's width, 36.
 */
public final class Migration0005NonceWidth implements Migration {

	/** The width of {@code EN_AUTH_NONCE.NONCE}. */
	public static final int NONCE_WIDTH = 64;

	private final DSLContext dsl;

	public Migration0005NonceWidth(DSLContext dsl) {
		this.dsl = dsl;
	}

	@Override
	public List<Step> steps() {
		return List.of(step("step01_widenTheNonce", this::widenTheNonce));
	}

	private void widenTheNonce() {
		dsl.alterTable(EN_AUTH_NONCE)
				.alterColumn(EN_AUTH_NONCE.NONCE)
				.set(SQLDataType.VARCHAR(NONCE_WIDTH)
						.nullable(false))
				.execute();
	}
}
