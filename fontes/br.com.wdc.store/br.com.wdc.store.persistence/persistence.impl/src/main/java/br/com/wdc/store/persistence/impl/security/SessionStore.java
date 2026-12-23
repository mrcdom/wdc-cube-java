package br.com.wdc.store.persistence.impl.security;

import static br.com.wdc.store.persistence.impl.scheme.Tables.EN_USER_SESSION;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.Set;

import org.jooq.DSLContext;
import org.jooq.Record;

import br.com.wdc.store.persistence.impl.StoreDSLContext;

/**
 * The sessions in the database ({@code EN_USER_SESSION}), so that every backend instance knows the sessions made on any
 * of them: who, the roles, the refresh token, and when the access token expires (UTC).
 */
final class SessionStore {

	void insert(AccessContext session) {
		var t = EN_USER_SESSION;
		dsl().insertInto(t)
				.set(t.SESSION_ID, session.sessionId())
				.set(t.USERID, session.userId())
				.set(t.USERNAME, session.userName())
				.set(t.ROLES, String.join(",", session.roles()))
				.set(t.REFRESH_TOKEN, session.refreshToken())
				.set(t.EXPIRES_AT, utc(session.expiresAt()))
				.execute();
	}

	/**
	 * Stores the renewal of a session (the login and the roles it read, its refresh token and its expiry), only if its
	 * refresh token is still {@code oldRefreshToken}: of two instances renewing the same token at once, one wins.
	 * {@code true} when this one did.
	 */
	boolean renew(AccessContext renewed, String oldRefreshToken) {
		var t = EN_USER_SESSION;
		return dsl().update(t)
				.set(t.USERNAME, renewed.userName())
				.set(t.ROLES, String.join(",", renewed.roles()))
				.set(t.REFRESH_TOKEN, renewed.refreshToken())
				.set(t.EXPIRES_AT, utc(renewed.expiresAt()))
				.where(t.SESSION_ID.eq(renewed.sessionId()))
				.and(t.REFRESH_TOKEN.eq(oldRefreshToken))
				.execute() == 1;
	}

	AccessContext findBySessionId(String sessionId) {
		return map(dsl().selectFrom(EN_USER_SESSION)
				.where(EN_USER_SESSION.SESSION_ID.eq(sessionId))
				.fetchOne());
	}

	AccessContext findByRefreshToken(String refreshToken) {
		return map(dsl().selectFrom(EN_USER_SESSION)
				.where(EN_USER_SESSION.REFRESH_TOKEN.eq(refreshToken))
				.fetchOne());
	}

	/** The ids of the user's sessions. */
	java.util.List<String> sessionIdsOf(Long userId) {
		return dsl().select(EN_USER_SESSION.SESSION_ID)
				.from(EN_USER_SESSION)
				.where(EN_USER_SESSION.USERID.eq(userId))
				.fetch(EN_USER_SESSION.SESSION_ID);
	}

	/** {@code true} when there was such a session. */
	boolean delete(String sessionId) {
		return dsl().deleteFrom(EN_USER_SESSION)
				.where(EN_USER_SESSION.SESSION_ID.eq(sessionId))
				.execute() > 0;
	}

	/** Drops the sessions whose access token expired before {@code cutoff}. */
	int deleteExpiredBefore(Instant cutoff) {
		return dsl().deleteFrom(EN_USER_SESSION)
				.where(EN_USER_SESSION.EXPIRES_AT.lt(utc(cutoff)))
				.execute();
	}

	// :: Internals

	private static AccessContext map(Record row) {
		if (row == null) {
			return null;
		}
		var t = EN_USER_SESSION;
		return new AccessContext(row.get(t.SESSION_ID), row.get(t.USERID), row.get(t.USERNAME), roles(row.get(t.ROLES)),
				row.get(t.EXPIRES_AT).toInstant(ZoneOffset.UTC), row.get(t.REFRESH_TOKEN));
	}

	private static Set<String> roles(String stored) {
		var roles = new LinkedHashSet<String>();
		if (stored != null) {
			for (var role : stored.split(",")) {
				if (!role.isBlank()) {
					roles.add(role.trim());
				}
			}
		}
		return Set.copyOf(roles);
	}

	private static LocalDateTime utc(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static DSLContext dsl() {
		return StoreDSLContext.BEAN.get();
	}
}
