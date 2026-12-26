package br.com.wdc.framework.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.function.Supplier;

import org.jooq.DSLContext;


/**
 * The nonces of the sign-in challenges: each one is for one user, single-use, and expires after a short TTL.
 * <p>
 * Kept in the database ({@code <prefix>AUTH_NONCE}), not in one instance's memory: a challenge answered by one backend
 * instance and the sign-in sent to another find the same nonce, and it is used up once, whichever consumes it first.
 */
public final class NonceStore {

	private static final Duration NONCE_TTL = Duration.ofSeconds(60);

	/** A nonce is this many random bytes, sent in Base64 URL without padding (32 characters). */
	private static final int NONCE_BYTES = 24;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final Supplier<DSLContext> dsl;
	private final AuthTables.AuthNonce t;

	public NonceStore(Supplier<DSLContext> dsl, AuthTables tables) {
		this.dsl = dsl;
		this.t = tables.authNonce;
	}

	/** A new nonce and when it expires. */
	public record Issued(String nonce, Instant expiresAt) {
	}

	/** Generates and stores a new nonce for {@code userName}'s sign-in. */
	public Issued generate(String userName) {
		var bytes = new byte[NONCE_BYTES];
		RANDOM.nextBytes(bytes);
		var nonce = Base64.getUrlEncoder()
				.withoutPadding()
				.encodeToString(bytes);
		// whole milliseconds: what the database keeps is what is answered
		var expiresAt = Instant.now().plus(NONCE_TTL).truncatedTo(ChronoUnit.MILLIS);
		dsl().insertInto(t.table)
				.set(t.nonce, nonce)
				.set(t.userName, LoginThrottle.key(userName == null ? "" : userName))
				.set(t.expiresAt, utc(expiresAt))
				.execute();
		return new Issued(nonce, expiresAt);
	}

	/**
	 * Consumes the nonce (single use, even when refused): {@code true} when it exists, has not expired and was made for
	 * {@code userName}. Of two consuming it at once, only the one whose delete took it says {@code true}.
	 */
	public boolean consume(String nonce, String userName) {
		if (nonce == null) {
			return false;
		}
		var row = dsl().select(t.userName, t.expiresAt)
				.from(t.table)
				.where(t.nonce.eq(nonce))
				.fetchOne();
		if (row == null) {
			return false;
		}
		var taken = dsl().deleteFrom(t.table)
				.where(t.nonce.eq(nonce))
				.execute() == 1;
		return taken
				&& Instant.now().isBefore(row.value2().toInstant(ZoneOffset.UTC))
				&& userName != null
				&& row.value1().equals(LoginThrottle.key(userName));
	}

	/** Removes expired nonces. Called periodically. */
	public void evictExpired() {
		dsl().deleteFrom(t.table)
				.where(t.expiresAt.lt(utc(Instant.now())))
				.execute();
	}

	private static LocalDateTime utc(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private DSLContext dsl() {
		return this.dsl.get();
	}
}
