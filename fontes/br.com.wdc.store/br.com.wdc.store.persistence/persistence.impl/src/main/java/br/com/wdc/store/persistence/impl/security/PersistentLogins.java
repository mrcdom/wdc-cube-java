package br.com.wdc.store.persistence.impl.security;

import static br.com.wdc.store.persistence.impl.scheme.Tables.EN_PERSISTENT_LOGIN;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

import org.jooq.DSLContext;

import br.com.wdc.store.persistence.impl.StoreDSLContext;

/**
 * The persistent sign-ins: what lets a client sign the user in again on its next run, without the password.
 * <p>
 * Each is a random token, given to the client once and kept by the server only as its SHA-256
 * ({@code EN_PERSISTENT_LOGIN.TOKEN_HASH}): a copy of the table opens nothing, and the token says nothing about the user.
 * The row holds whose it is, what the user was when the sign-in was proved (the stamp of the login, the roles and the
 * verifier, which never leaves the server) and until when it is good. A sign-out removes its row ({@link #remove}), and a
 * change of the user, or its deletion, removes them all ({@link #removeAllOf}); the stamp still refuses one given while
 * such a change was being committed. Kept in the database, so any instance signs in with a token another gave.
 */
public final class PersistentLogins {

	/** How long a persistent sign-in is good after the sign-in that gave it. */
	public static final Duration TTL = Duration.ofDays(30);

	private static final SecureRandom RANDOM = new SecureRandom();

	/** What a persistent token stands for: whose it is, and what the user was when it was given. */
	public record Entry(long userId, String stamp) {
	}

	/** A new persistent token for {@code userId}, who was {@code stamp} when the sign-in was proved. */
	public String create(long userId, String stamp) {
		var bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		var token = Base64.getUrlEncoder()
				.withoutPadding()
				.encodeToString(bytes);
		dsl().insertInto(EN_PERSISTENT_LOGIN)
				.set(EN_PERSISTENT_LOGIN.TOKEN_HASH, hashOf(token))
				.set(EN_PERSISTENT_LOGIN.USERID, userId)
				.set(EN_PERSISTENT_LOGIN.STAMP, stamp)
				.set(EN_PERSISTENT_LOGIN.EXPIRES_AT, utc(Instant.now()
						.plus(TTL)))
				.execute();
		return token;
	}

	/** What {@code token} stands for; {@code null} when no such token was given, or it expired (and then it is gone). */
	public Entry find(String token) {
		var hash = hashOf(token);
		var row = dsl().select(EN_PERSISTENT_LOGIN.USERID, EN_PERSISTENT_LOGIN.STAMP, EN_PERSISTENT_LOGIN.EXPIRES_AT)
				.from(EN_PERSISTENT_LOGIN)
				.where(EN_PERSISTENT_LOGIN.TOKEN_HASH.eq(hash))
				.fetchOne();
		if (row == null) {
			return null;
		}
		if (!Instant.now()
				.isBefore(row.value3()
						.toInstant(ZoneOffset.UTC))) {
			remove(token);
			return null;
		}
		return new Entry(row.value1(), row.value2());
	}

	/** Ends the persistent sign-in of {@code token}; one that does not exist changes nothing. */
	public void remove(String token) {
		dsl().deleteFrom(EN_PERSISTENT_LOGIN)
				.where(EN_PERSISTENT_LOGIN.TOKEN_HASH.eq(hashOf(token)))
				.execute();
	}

	/** Ends every persistent sign-in of {@code userId}. */
	public void removeAllOf(long userId) {
		dsl().deleteFrom(EN_PERSISTENT_LOGIN)
				.where(EN_PERSISTENT_LOGIN.USERID.eq(userId))
				.execute();
	}

	/** Removes the expired ones. Called periodically. */
	public void evictExpired() {
		dsl().deleteFrom(EN_PERSISTENT_LOGIN)
				.where(EN_PERSISTENT_LOGIN.EXPIRES_AT.lt(utc(Instant.now())))
				.execute();
	}

	/** The SHA-256 of the token, in Base64: what the server keeps. */
	static String hashOf(String token) {
		try {
			return Base64.getEncoder()
					.encodeToString(MessageDigest.getInstance("SHA-256")
							.digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError("SHA-256 not available", e);
		}
	}

	private static LocalDateTime utc(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static DSLContext dsl() {
		return StoreDSLContext.BEAN.get();
	}
}
