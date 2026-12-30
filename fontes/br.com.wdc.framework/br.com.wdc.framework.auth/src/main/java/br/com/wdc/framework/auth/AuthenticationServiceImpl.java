package br.com.wdc.framework.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongConsumer;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.exception.TooManyRequestsException;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.framework.api.security.ScramVerifier;
import br.com.wdc.framework.domain.security.AuthResult;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.domain.security.ChallengeResult;
import br.com.wdc.framework.domain.security.LoginKey;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.persistence.transaction.TransactionScope;

/**
 * Signs users in with SCRAM-SHA-256 ({@link Scram}) against the verifier each user has ({@link AuthUsers}), and keeps the
 * sessions ({@link AccessContextCache}) and their JWTs. Sessions and challenges are kept in the database
 * ({@link AuthTables}), so that any backend instance carries on what another began.
 * <p>
 * The answers do not tell whether a user exists: an unknown user gets a challenge with made-up parameters, the same
 * for the same name, and a refusal costs the same work. Failed sign-ins on one account are slowed down
 * ({@link LoginThrottle}), whichever way they come in.
 */
public final class AuthenticationServiceImpl implements AuthenticationService, AutoCloseable {

	private static final Log LOG = Log.getLogger(AuthenticationServiceImpl.class);
	private static final String HMAC_ALGORITHM = "HmacSHA256";
	private static final Duration EVICTION_DELAY = Duration.ofMinutes(10);
	private static final Duration EVICTION_PERIOD = Duration.ofHours(1);

	private final AuthUsers users;
	private final AuthMeters meters;
	private final AccessContextCache cache;
	private final NonceStore nonceStore;
	private final LoginThrottle throttle;
	private final PersistentLogins persistentLogins;
	private final SessionEvents events;
	private final Registration eviction;
	private final CopyOnWriteArrayList<LongConsumer> userListeners = new CopyOnWriteArrayList<>();
	private final CopyOnWriteArrayList<Runnable> missedListeners = new CopyOnWriteArrayList<>();
	private final Scram scram = new Scram(new JceCryptoProvider());

	/** The key of the made-up salts: derived from the JWT secret, so they stay the same across restarts. */
	private final byte[] decoySaltKey;

	/** What an unknown user's proof is checked against, so a refusal takes the same work either way. */
	private final ScramVerifier decoyVerifier = scram.verifier("decoy", new byte[ScramVerifier.SALT_SIZE], 1);

	public AuthenticationServiceImpl(AuthSettings settings) {
		this.users = settings.users();
		this.meters = settings.meters();
		this.cache = new AccessContextCache(settings);
		this.events = settings.events();
		this.events.listenToUsers(this::userSessionsEnded, this::noticesMissed);
		this.nonceStore = new NonceStore(settings.dsl(), settings.tables());
		this.throttle = new LoginThrottle(settings.dsl(), settings.tables(), settings.throttle());
		this.persistentLogins = new PersistentLogins(settings.dsl(), settings.tables());
		this.decoySaltKey = hmac("wdc-store-scram-decoy".getBytes(StandardCharsets.UTF_8),
				settings.jwtSecret()
						.getBytes(StandardCharsets.UTF_8));

		// Schedules periodic cleanup of expired sessions, nonces and forgotten sign-in failures.
		// A 1h interval is enough: refresh TTL is 7 days, nonce TTL is 1 min, failures are forgotten after 1 h.
		this.eviction = settings.scheduler()
				.scheduleAtFixedRate(this::evictExpired, EVICTION_DELAY, EVICTION_PERIOD);
	}

	/** Cancels the hourly eviction; the service still answers. The server pushes it on its clean-up. */
	@Override
	public void close() {
		this.eviction.remove();
	}

	@Override
	public ChallengeResult challenge(String userName) {
		var verifier = userName == null ? null : ScramVerifier.parse(verifierOf(findUser(userName)));
		var salt = verifier != null ? verifier.salt() : decoySalt(userName == null ? "" : userName);
		var iterations = verifier != null ? verifier.iterations() : ScramVerifier.DEFAULT_ITERATIONS;
		var issued = nonceStore.generate(userName);
		return new ChallengeResult(issued.nonce(), Base64.getEncoder().encodeToString(salt), iterations,
				issued.expiresAt());
	}

	/**
	 * A sign-in, a renewal or a sign-in by persistent token that succeeded, with the user as it was read last: what the
	 * answer greets, with no read of its own. A change of the user committed after that read ends the session.
	 */
	public record Started(AuthResult result, AuthUser user) {
	}

	@Override
	public AuthResult login(String userName, String proof, String nonce, boolean persistent) {
		return resultOf(signIn(userName, proof, nonce, persistent));
	}

	/** {@link #login}, with the user it was checked against; {@code null} when refused. */
	public Started signIn(String userName, String proof, String nonce, boolean persistent) {
		if (userName == null || proof == null || nonce == null) {
			return null;
		}

		try {
			throttle.attempt(userName); // counted as a failure until it succeeds
		} catch (TooManyRequestsException e) {
			meters.throttled();
			throw e;
		}

		var user = findUser(userName);
		var verifier = ScramVerifier.parse(verifierOf(user));
		var authMessage = Scram.authMessage(userName, nonce);
		byte[] proofBytes;
		try {
			proofBytes = Base64.getDecoder().decode(proof);
		} catch (IllegalArgumentException notBase64) {
			proofBytes = new byte[0];
		}
		// the nonce and the proof are both checked, and the proof even without a user: the same work for every refusal
		var nonceOk = nonceStore.consume(nonce, userName);
		var proofOk = scram.verifyProof(verifier != null ? verifier : decoyVerifier, authMessage, proofBytes);

		if (user == null || verifier == null || !nonceOk || !proofOk) {
			meters.refused();
			LOG.warn("Login refused: {}", nonceOk ? "wrong credentials" : "invalid, expired or foreign nonce");
			return null;
		}
		throttle.succeeded(userName);

		var session = cache.createSession(user.id(), user.login(), Set.copyOf(user.roles()));
		try {
			var now = findUser(userName);
			if (!user.sameAs(now)) {
				// the user changed between the read and the session (a new role, login or password, ending its
				// sessions): the session carries what it was, and is ended; signing in again takes what it is
				cache.endSession(session.sessionId());
				meters.refused();
				LOG.warn("Login refused: the user changed while signing in");
				return null;
			}
			meters.signedIn();
			var accessToken = JwtUtil.create(session.sessionId(), user.id(), user.login(), session.expiresAt(),
					cache.jwtSecret());
			var serverSignature = Base64.getEncoder()
					.encodeToString(scram.serverSignature(verifier.serverKey(), authMessage));
			// what the user was when the proof was checked: a change committed since makes it worthless at once
			var persistentToken = persistent ? persistentLogins.create(user.id(), user.stamp()) : null;
			return new Started(new AuthResult(user.id(), accessToken, session.refreshToken(), session.expiresAt(),
					serverSignature, persistentToken), now);
		} catch (RuntimeException | Error failed) {
			this.end(session, failed);
			throw failed;
		}
	}

	@Override
	public AuthResult refresh(String refreshToken) {
		return resultOf(renew(refreshToken));
	}

	/** {@link #refresh}, with the user the renewal read; {@code null} when refused. */
	public Started renew(String refreshToken) {
		if (refreshToken == null) {
			return null;
		}

		var read = new AtomicReference<AuthUser>();
		var session = cache.refresh(refreshToken, userId -> {
			var user = users.byId(userId);
			read.set(user);
			return user;
		});
		if (session == null) {
			return null;
		}
		meters.renewed();

		var accessToken = JwtUtil.create(session.sessionId(), session.userId(), session.userName(), session.expiresAt(),
				cache.jwtSecret());

		// a refresh proves nothing about the password: no server signature
		return new Started(new AuthResult(session.userId(), accessToken, session.refreshToken(), session.expiresAt(),
				null, null), read.get());
	}

	@Override
	public void logout(String refreshToken, String persistentToken) {
		if (refreshToken != null) {
			cache.removeByRefreshToken(refreshToken);
		}
		if (persistentToken != null && !persistentToken.isBlank()) {
			persistentLogins.remove(persistentToken);
		}
	}

	/**
	 * Ends the user's sessions on every instance, and their persistent sign-ins, and, once the change that ends them
	 * commits — at once, with no transaction —, tells who keeps that user signed in (the remote views, which learn it at once instead of on their
	 * next call): this instance's listeners ({@link #onUserSessionsEnded}) and the other instances. A change rolled back
	 * signs no one out.
	 */
	@Override
	public void endSessionsOf(Long userId) {
		if (userId == null) {
			return;
		}
		cache.endSessionsOf(userId);
		persistentLogins.removeAllOf(userId);
		var transaction = TransactionScope.current();
		if (transaction != null) {
			transaction.afterCommit(() -> {
				// a persistent sign-in made after the first removal and before the commit read the user as it was
				persistentLogins.removeAllOf(userId);
				tellUserSessionsEnded(userId);
			});
		} else {
			tellUserSessionsEnded(userId);
		}
	}

	/**
	 * Calls {@code listener} with the id of each user whose sessions were ended, here or on another instance. Closing
	 * the result stops it.
	 */
	public AutoCloseable onUserSessionsEnded(LongConsumer listener) {
		userListeners.add(listener);
		return () -> userListeners.remove(listener);
	}

	/**
	 * Calls {@code listener} when notices of the other instances may have been missed: a user's sessions may have been
	 * ended meanwhile, and nobody said so. Whoever keeps a user signed in checks it then ({@link AuthUser#stamp}). Closing
	 * the result stops it.
	 */
	public AutoCloseable onNoticesMissed(Runnable listener) {
		missedListeners.add(listener);
		return () -> missedListeners.remove(listener);
	}

	private void tellUserSessionsEnded(long userId) {
		userSessionsEnded(userId);
		events.userSessionsEnded(userId);
	}

	private void userSessionsEnded(long userId) {
		for (var listener : userListeners) {
			try {
				listener.accept(userId);
			} catch (RuntimeException e) {
				LOG.error("Telling that the sessions of user {} ended", userId, e);
			}
		}
	}

	private void noticesMissed() {
		for (var listener : missedListeners) {
			try {
				listener.run();
			} catch (RuntimeException e) {
				LOG.error("Telling that notices may have been missed", e);
			}
		}
	}

	@Override
	public SecurityContext resolveToken(String jwtToken) {
		var claims = JwtUtil.validate(jwtToken, cache.jwtSecret());
		if (claims == null) {
			return null;
		}
		// only an access token carries a session: the persistent one does not open the API
		return claims.sessionId() == null ? null : cache.getBySessionId(claims.sessionId());
	}

	@Override
	public AuthResult loginWithPersistentToken(String persistentToken) {
		return resultOf(resume(persistentToken));
	}

	/** {@link #loginWithPersistentToken}, with the user it was checked against; {@code null} when refused. */
	public Started resume(String persistentToken) {
		if (persistentToken == null || persistentToken.isBlank()) {
			return null;
		}
		var entry = persistentLogins.find(persistentToken);
		if (entry == null) {
			LOG.debug("Persistent token refused: never given, ended or expired");
			return null;
		}

		var user = users.byId(entry.userId());
		// the user is still what it was when the sign-in was proved: a change removes its persistent sign-ins, and one
		// given while the change was being committed is refused here
		if (user == null || !entry.stamp()
				.equals(user.stamp())) {
			persistentLogins.remove(persistentToken);
			LOG.info("Persistent token refused: user {} changed, or is gone, since it was given", entry.userId());
			return null;
		}

		var session = cache.createSession(user.id(), user.login(), Set.copyOf(user.roles()));
		try {
			var now = users.byId(entry.userId());
			if (!user.sameAs(now)) {
				cache.endSession(session.sessionId()); // changed meanwhile: the session carries what it was
				return null;
			}
			var accessToken = JwtUtil.create(session.sessionId(), user.id(), user.login(), session.expiresAt(),
					cache.jwtSecret());

			LOG.info("Auto-login via persistent token for user: {} ({})", user.login(), user.id());
			return new Started(new AuthResult(user.id(), accessToken, session.refreshToken(), session.expiresAt(),
					null, null), now);
		} catch (RuntimeException | Error failed) {
			this.end(session, failed);
			throw failed;
		}
	}

	/**
	 * Ends a session just opened that a later step of its sign-in could not finish (the user read again, the token,
	 * the persistent sign-in): no one holds it, and it would stay open until it expired. A failure of the ending is
	 * kept in {@code failed}.
	 */
	private void end(AccessContext session, Throwable failed) {
		try {
			cache.endSession(session.sessionId());
		} catch (RuntimeException endFailed) {
			failed.addSuppressed(endFailed);
		}
	}

	/** The application's users, as the settings gave them. */
	public AuthUsers users() {
		return users;
	}

	// :: Internal

	/** The sessions this instance holds in memory now. */
	public int liveSessions() {
		return cache.size();
	}

	/** Drops the expired sessions and persistent sign-ins, the challenges nobody answered and the forgotten failures. */
	public void evictExpired() {
		try {
			cache.evictExpired();
			persistentLogins.evictExpired();
			nonceStore.evictExpired();
			throttle.evictExpired();
		} catch (RuntimeException e) {
			LOG.error("Evicting expired sessions", e);
		}
	}

	/** The user whose login this is ({@link AuthUsers#byLogin}); {@code null} when there is none. */
	private AuthUser findUser(String userName) {
		return users.byLogin(userName);
	}

	private static AuthResult resultOf(Started started) {
		return started == null ? null : started.result();
	}

	private static String verifierOf(AuthUser user) {
		return user == null ? null : user.verifier();
	}

	/**
	 * A made-up salt for a user that does not exist: the same for the same login, unrelated to any real one. The login
	 * is taken as the user is looked up ({@link #findUser}), so its spellings are answered alike either way.
	 */
	private byte[] decoySalt(String userName) {
		// the login as the lookup takes it: two spellings of one login get the same salt, whether the user exists or not
		var mac = hmac(decoySaltKey, LoginKey.of(userName)
				.getBytes(StandardCharsets.UTF_8));
		var salt = new byte[ScramVerifier.SALT_SIZE];
		System.arraycopy(mac, 0, salt, 0, salt.length);
		return salt;
	}

	private static byte[] hmac(byte[] key, byte[] data) {
		try {
			var mac = Mac.getInstance(HMAC_ALGORITHM);
			mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
			return mac.doFinal(data);
		} catch (Exception e) {
			throw new AssertionError("HMAC-SHA256 failed", e);
		}
	}
}
