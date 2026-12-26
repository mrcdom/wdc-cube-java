package br.com.wdc.framework.auth;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Record6;
import org.jooq.SelectJoinStep;


/**
 * The sessions in the database ({@code <prefix>USER_SESSION}), so that every backend instance knows the sessions made on any
 * of them: who, the roles, the refresh token, and when the access token expires (UTC).
 */
final class SessionStore {

	private final Supplier<DSLContext> dsl;
	private final AuthTables.UserSession t;

	SessionStore(Supplier<DSLContext> dsl, AuthTables.UserSession table) {
		this.dsl = dsl;
		this.t = table;
	}

	void insert(AccessContext session) {
		dsl().insertInto(t.table)
				.set(t.sessionId, session.sessionId())
				.set(t.userId, session.userId())
				.set(t.userName, session.userName())
				.set(t.roles, String.join(",", session.roles()))
				.set(t.refreshToken, session.refreshToken())
				.set(t.expiresAt, utc(session.expiresAt()))
				.execute();
	}

	/**
	 * Stores the renewal of a session (the login and the roles it read, its refresh token and its expiry), only if its
	 * refresh token is still {@code oldRefreshToken}: of two instances renewing the same token at once, one wins.
	 * {@code true} when this one did.
	 */
	boolean renew(AccessContext renewed, String oldRefreshToken) {
		return dsl().update(t.table)
				.set(t.userName, renewed.userName())
				.set(t.roles, String.join(",", renewed.roles()))
				.set(t.refreshToken, renewed.refreshToken())
				.set(t.expiresAt, utc(renewed.expiresAt()))
				.where(t.sessionId.eq(renewed.sessionId()))
				.and(t.refreshToken.eq(oldRefreshToken))
				.execute() == 1;
	}

	AccessContext findBySessionId(String sessionId) {
		return map(selectSessions()
				.where(t.sessionId.eq(sessionId))
				.fetchOne());
	}

	AccessContext findByRefreshToken(String refreshToken) {
		return map(selectSessions()
				.where(t.refreshToken.eq(refreshToken))
				.fetchOne());
	}

	/** The ids of the user's sessions. */
	List<String> sessionIdsOf(Long userId) {
		return dsl().select(t.sessionId)
				.from(t.table)
				.where(t.userId.eq(userId))
				.fetch(t.sessionId);
	}

	/** {@code true} when there was such a session. */
	boolean delete(String sessionId) {
		return dsl().deleteFrom(t.table)
				.where(t.sessionId.eq(sessionId))
				.execute() > 0;
	}

	/** Drops the sessions whose access token expired before {@code cutoff}. */
	int deleteExpiredBefore(Instant cutoff) {
		return dsl().deleteFrom(t.table)
				.where(t.expiresAt.lt(utc(cutoff)))
				.execute();
	}

	// :: Internals

	/** The columns of a session, typed: a table reached by its name alone reads its values as the driver gives them. */
	private SelectJoinStep<Record6<String, Long, String, String, String, LocalDateTime>> selectSessions() {
		return dsl().select(t.sessionId, t.userId, t.userName, t.roles, t.refreshToken, t.expiresAt)
				.from(t.table);
	}

	private AccessContext map(Record row) {
		if (row == null) {
			return null;
		}
		return new AccessContext(row.get(t.sessionId), row.get(t.userId), row.get(t.userName), roles(row.get(t.roles)),
				row.get(t.expiresAt).toInstant(ZoneOffset.UTC), row.get(t.refreshToken));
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

	private DSLContext dsl() {
		return this.dsl.get();
	}
}
