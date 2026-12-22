package br.com.wdc.store.persistence.impl.security;

import java.time.Instant;
import java.util.Set;

import br.com.wdc.framework.domain.security.SecurityContext;

/**
 * {@link SecurityContext} implementation for an authenticated session.
 * Holds the session id, the user's id, login and roles, when its access token expires and its refresh token.
 */
public final class AccessContext implements SecurityContext {

	private final String sessionId;
	private final Long userId;
	private final String userName;
	private final Set<String> roles;
	private final Instant expiresAt;
	private final String refreshToken;

	public AccessContext(String sessionId, Long userId, String userName, Set<String> roles,
			Instant expiresAt, String refreshToken) {
		this.sessionId = sessionId;
		this.userId = userId;
		this.userName = userName;
		this.roles = roles;
		this.expiresAt = expiresAt;
		this.refreshToken = refreshToken;
	}

	/** The session's id: what its access tokens carry ({@code sid}), the same across refreshes. */
	public String sessionId() {
		return sessionId;
	}

	@Override
	public Long userId() {
		return userId;
	}

	@Override
	public String userName() {
		return userName;
	}

	@Override
	public Set<String> roles() {
		return roles;
	}

	public Instant expiresAt() {
		return expiresAt;
	}

	public String refreshToken() {
		return refreshToken;
	}

	public boolean isExpired() {
		return isExpiredAt(Instant.now());
	}

	/** Expired from {@link #expiresAt} on, as its access token is ({@code JwtUtil.validate}). */
	public boolean isExpiredAt(Instant now) {
		return !now.isBefore(expiresAt);
	}
}
