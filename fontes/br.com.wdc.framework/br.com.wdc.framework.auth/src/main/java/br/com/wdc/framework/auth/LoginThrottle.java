package br.com.wdc.framework.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.function.Supplier;

import org.jooq.DSLContext;
import org.jooq.exception.IntegrityConstraintViolationException;

import br.com.wdc.framework.domain.exception.ConstraintViolationException;
import br.com.wdc.framework.domain.exception.TooManyRequestsException;
import br.com.wdc.framework.domain.security.LoginKey;

/**
 * Slows down password guessing on one account, whatever the way in (the REST API or a view whose presenters run on the
 * server). After {@code freeFailures} failed sign-ins in a row, each new attempt waits — {@code firstWait}, doubling
 * with each failure, up to {@code maxWait}; a success clears the count. A wait, not a lock: the user signs in once it
 * passes, and no one can lock an account out for good by failing on purpose. Failures older than {@code forgetAfter}
 * are forgotten.
 * <p>
 * Kept in the database ({@code <prefix>LOGIN_FAILURE}: the count and the last failure, in UTC), not in one instance's
 * memory: with several backend instances, attempts spread over them count as one. Each attempt is counted when it is
 * made, in one step with the check of the wait ({@link #attempt}), and a success clears the count. It complements the per-address limit of {@code /api/auth}, which can't tell a crowd of
 * addresses aiming at one account.
 */
public final class LoginThrottle {

	/** The width of {@code USERNAME}: a longer name is kept by its hash. */
	private static final int MAX_KEY = LoginKey.MAX_LENGTH;

	/** Reads of the count an attempt makes at most, when other attempts keep counting before it. */
	private static final int MAX_ROUNDS = 8;

	/**
	 * How failures wait: after {@code freeFailures} in a row, {@code firstWait}, doubling with each failure, up to
	 * {@code maxWait}; failures older than {@code forgetAfter} are forgotten. Time is {@code clock}'s.
	 */
	public record Policy(int freeFailures, Duration firstWait, Duration maxWait, Duration forgetAfter, Clock clock) {

		/** 5 free failures, then 30 s doubling up to 15 min; failures forgotten after 1 h. */
		public static final Policy DEFAULT = new Policy(5, Duration.ofSeconds(30), Duration.ofMinutes(15),
				Duration.ofHours(1), Clock.systemUTC());
	}

	private final Supplier<DSLContext> dsl;
	private final AuthTables.LoginFailure t;
	private final int freeFailures;
	private final Duration firstWait;
	private final Duration maxWait;
	private final Duration forgetAfter;
	private final Clock clock;

	public LoginThrottle(Supplier<DSLContext> dsl, AuthTables tables, Policy policy) {
		this.dsl = dsl;
		this.t = tables.loginFailure;
		this.freeFailures = policy.freeFailures();
		this.firstWait = policy.firstWait();
		this.maxWait = policy.maxWait();
		this.forgetAfter = policy.forgetAfter();
		this.clock = policy.clock();
	}

	/**
	 * An attempt to sign in as {@code userName}: refused while it must wait ({@link TooManyRequestsException} with the
	 * seconds left), counted as a failure otherwise — until it succeeds ({@link #succeeded}), which clears the count.
	 * The check and the count are one step: an {@code UPDATE} conditioned on the count and the instant read, so attempts
	 * that come together — on one instance or several — are counted one after the other, and those past the free ones
	 * wait, instead of all passing the check before any failure is counted. An account with no failure kept has its
	 * first counted by one {@code INSERT … ON CONFLICT DO NOTHING}, with nothing to check: a sign-in that succeeds
	 * writes that row and deletes it, two statements.
	 */
	public void attempt(String userName) {
		var key = key(userName);
		// an account with no failure kept: its first is counted in one statement, with nothing to wait for
		var first = dsl().insertInto(t.table)
				.set(t.userName, key)
				.set(t.failures, 1)
				.set(t.lastFailure, utc(Instant.now(clock)))
				.onConflict(t.key)
				.doNothing()
				.execute();
		if (first == 1) {
			return;
		}
		for (int round = 0; round < MAX_ROUNDS; round++) {
			var row = dsl().select(t.failures, t.lastFailure)
					.from(t.table)
					.where(t.userName.eq(key))
					.fetchOne();
			var now = Instant.now(clock);
			if (row == null) {
				try {
					dsl().insertInto(t.table)
							.set(t.userName, key)
							.set(t.failures, 1)
							.set(t.lastFailure, utc(now))
							.execute();
					return;
				} catch (ConstraintViolationException | IntegrityConstraintViolationException countedByAnother) {
					// another attempt counted first: read it again (the framework's exception with its data guard, the
					// jOOQ one with a DSL without it)
					continue;
				}
			}
			var last = row.value2().toInstant(ZoneOffset.UTC);
			var failures = last.plus(forgetAfter).isBefore(now) ? 0 : row.value1();
			var wait = waitAfter(failures);
			if (wait != null) {
				var left = Duration.between(now, last.plus(wait));
				if (!left.isNegative() && !left.isZero()) {
					throw new TooManyRequestsException("Too many failed sign-ins: try again later",
							(left.toMillis() + 999) / 1000);
				}
			}
			int counted = dsl().update(t.table)
					.set(t.failures, failures + 1)
					.set(t.lastFailure, utc(now))
					.where(t.userName.eq(key))
					.and(t.failures.eq(row.value1()))
					.and(t.lastFailure.eq(row.value2()))
					.execute();
			if (counted == 1) {
				return;
			}
			// another attempt counted between the read and the update: read again, and wait if it is past the free ones
		}
		throw new TooManyRequestsException("Too many sign-ins at once: try again", 1L);
	}

	/** The attempt succeeded: the count starts over. */
	public void succeeded(String userName) {
		dsl().deleteFrom(t.table)
				.where(t.userName.eq(key(userName)))
				.execute();
	}

	/** Drops the failures already forgotten. */
	public void evictExpired() {
		var cutoff = utc(Instant.now(clock).minus(forgetAfter));
		dsl().deleteFrom(t.table)
				.where(t.lastFailure.lt(cutoff))
				.execute();
	}

	/** The wait after {@code failures} in a row: {@code null} while they are free. */
	private Duration waitAfter(int failures) {
		int over = failures - freeFailures;
		if (over <= 0) {
			return null;
		}
		var wait = firstWait.multipliedBy(1L << Math.min(over - 1, 20));
		return wait.compareTo(maxWait) > 0 ? maxWait : wait;
	}

	private DSLContext dsl() {
		return this.dsl.get();
	}

	private static LocalDateTime utc(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	/** How a user name is kept: as the login is unique ({@link LoginKey#of}), a longer one than the column by its SHA-256. */
	static String key(String userName) {
		var key = LoginKey.of(userName);
		if (key.length() <= MAX_KEY) {
			return key;
		}
		try {
			var digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
			return "#" + HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException e) {
			throw new AssertionError("SHA-256 not available", e);
		}
	}
}
