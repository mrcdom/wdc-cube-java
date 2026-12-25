package br.com.wdc.framework.domain.security;

import java.time.Instant;

/**
 * The server's challenge for one user's sign-in: a single-use {@code nonce} and the parameters of the user's
 * verifier — the {@code salt} (Base64) and the {@code iterations} — so the client derives the same key. An unknown
 * user gets made-up parameters, the same every time, so the answer does not tell whether the user exists.
 */
public record ChallengeResult(String nonce, String salt, int iterations, Instant expiresAt) {}
