package br.com.wdc.framework.domain.security;

import br.com.wdc.framework.api.security.Scram;

import java.time.Instant;

/**
 * Result of a successful login or refresh operation.
 *
 * @param serverSignature the server's SCRAM signature (Base64) over the exchange: what the client checks against
 *                        {@link Scram.ClientResponse#serverIsAuthentic}; {@code null} on a refresh or a sign-in by
 *                        persistent token, which prove nothing about the password
 * @param persistentToken the token that signs the user in again on the client's next run
 *                        ({@link AuthenticationService#loginWithPersistentToken}), when the sign-in asked for one; {@code null} otherwise
 */
public record AuthResult(
        Long userId,
        String accessToken,
        String refreshToken,
        Instant expiresAt,
        String serverSignature,
        String persistentToken) {}
