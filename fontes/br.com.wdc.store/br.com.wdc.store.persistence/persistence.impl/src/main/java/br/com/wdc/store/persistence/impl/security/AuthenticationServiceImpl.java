package br.com.wdc.store.persistence.impl.security;

import br.com.wdc.store.domain.user.LoginKey;
import static br.com.wdc.store.persistence.impl.scheme.tables.EnUser.EN_USER;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.function.LongConsumer;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.domain.exception.TooManyRequestsException;
import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.domain.security.ChallengeResult;
import br.com.wdc.framework.domain.security.AuthResult;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.framework.api.security.ScramVerifier;
import br.com.wdc.framework.domain.security.SecurityContext;
import br.com.wdc.framework.persistence.transaction.TransactionScope;
import br.com.wdc.store.domain.security.Role;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserCriteria;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.persistence.impl.repository.UserRepositoryImpl;

/**
 * Signs users in with SCRAM-SHA-256 ({@link Scram}) against the verifier each user has in the database, and keeps the
 * sessions ({@link AccessContextCache}) and their JWTs. Sessions and challenges are kept in the database, so that any
 * backend instance carries on what another began. Reads the credentials, the verifier included, from the user
 * repository itself — the data policies guard the REST API, not the repositories.
 * <p>
 * The answers do not tell whether a user exists: an unknown user gets a challenge with made-up parameters, the same
 * for the same name, and a refusal costs the same work. Failed sign-ins on one account are slowed down
 * ({@link LoginThrottle}), whichever way they come in.
 */
public final class AuthenticationServiceImpl implements AuthenticationService {

	private static final Log LOG = Log.getLogger(AuthenticationServiceImpl.class);
	private static final String HMAC_ALGORITHM = "HmacSHA256";

	private final UserRepository rawUserRepo;
	private final AccessContextCache cache;
	private final NonceStore nonceStore;
	private final LoginThrottle throttle;
	private final PersistentLogins persistentLogins = new PersistentLogins();
	private final SessionEvents events;
	private final java.util.concurrent.CopyOnWriteArrayList<LongConsumer> userListeners =
			new java.util.concurrent.CopyOnWriteArrayList<>();
	private final java.util.concurrent.CopyOnWriteArrayList<Runnable> missedListeners =
			new java.util.concurrent.CopyOnWriteArrayList<>();
	private final Scram scram = new Scram(new JceCryptoProvider());

	/** The key of the made-up salts: derived from the JWT secret, so they stay the same across restarts. */
	private final byte[] decoySaltKey;

	/** What an unknown user's proof is checked against, so a refusal takes the same work either way. */
	private final ScramVerifier decoyVerifier = scram.verifier("decoy", new byte[ScramVerifier.SALT_SIZE], 1);

	public AuthenticationServiceImpl(UserRepository rawUserRepo, String jwtSecret) {
		this(rawUserRepo, jwtSecret, SessionEvents.NONE, new LoginThrottle());
	}

	/**
	 * @param events how the other backend instances learn of the sessions that change here, and this one of theirs
	 */
	public AuthenticationServiceImpl(UserRepository rawUserRepo, String jwtSecret, SessionEvents events,
			LoginThrottle throttle) {
		this(rawUserRepo, jwtSecret, Duration.ofDays(7), events, throttle);
	}

	/**
	 * @param refreshTokenTtl how long a refresh token renews its session, counted from the end of its access token
	 * @param events how the other backend instances learn of the sessions that change here, and this one of theirs
	 */
	public AuthenticationServiceImpl(UserRepository rawUserRepo, String jwtSecret, Duration refreshTokenTtl,
			SessionEvents events, LoginThrottle throttle) {
		this.rawUserRepo = rawUserRepo;
		this.cache = new AccessContextCache(jwtSecret, refreshTokenTtl, events);
		this.events = events;
		events.listenToUsers(this::userSessionsEnded, this::noticesMissed);
		this.nonceStore = new NonceStore();
		this.throttle = throttle;
		this.decoySaltKey = hmac("wdc-store-scram-decoy".getBytes(StandardCharsets.UTF_8),
				jwtSecret.getBytes(StandardCharsets.UTF_8));

		// Schedules periodic cleanup of expired sessions, nonces and forgotten sign-in failures.
		// A 1h interval is enough: refresh TTL is 7 days, nonce TTL is 1 min, failures are forgotten after 1 h.
		var scheduler = ScheduledExecutor.BEAN.get();
		if (scheduler != null) {
			scheduler.scheduleAtFixedRate(this::evictExpired, Duration.ofMinutes(10), Duration.ofHours(1));
		}
	}

	@Override
	public ChallengeResult challenge(String userName) {
		var verifier = userName == null ? null : ScramVerifier.parse(passwordOf(findUser(userName)));
		var salt = verifier != null ? verifier.salt() : decoySalt(userName == null ? "" : userName);
		var iterations = verifier != null ? verifier.iterations() : ScramVerifier.DEFAULT_ITERATIONS;
		var issued = nonceStore.generate(userName);
		return new ChallengeResult(issued.nonce(), Base64.getEncoder().encodeToString(salt), iterations,
				issued.expiresAt());
	}

	@Override
	public AuthResult login(String userName, String proof, String nonce, boolean persistent) {
		if (userName == null || proof == null || nonce == null) {
			return null;
		}

		try {
			throttle.attempt(userName); // counted as a failure until it succeeds
		} catch (TooManyRequestsException e) {
			SecurityMeters.THROTTLED.increment();
			throw e;
		}

		var user = findUser(userName);
		var verifier = ScramVerifier.parse(passwordOf(user));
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
			SecurityMeters.REFUSED.increment();
			LOG.warn("Login refused: {}", nonceOk ? "wrong credentials" : "invalid, expired or foreign nonce");
			return null;
		}
		throttle.succeeded(userName);

		var roles = Role.parse(user.roles());
		var session = cache.createSession(user.id(), user.userName(), Role.names(roles));
		if (!sameAsNow(user, findUser(userName))) {
			// the user changed between the read and the session (a new role, login or password, ending its sessions):
			// the session carries what it was, and is ended; signing in again takes what it is
			cache.endSession(session.sessionId());
			SecurityMeters.REFUSED.increment();
			LOG.warn("Login refused: the user changed while signing in");
			return null;
		}
		SecurityMeters.SIGNED_IN.increment();
		var accessToken = JwtUtil.create(session.sessionId(), user.id(), user.userName(), session.expiresAt(),
				cache.jwtSecret());
		var serverSignature = Base64.getEncoder().encodeToString(scram.serverSignature(verifier.serverKey(), authMessage));
		// what the user was when the proof was checked: a change committed since makes it worthless at once
		var persistentToken = persistent
				? persistentLogins.create(user.id(), UserRepositoryImpl.sessionStampOf(user.userName(), user.roles(),
						passwordOf(user)))
				: null;
		return new AuthResult(user.id(), accessToken, session.refreshToken(), session.expiresAt(),
				serverSignature, persistentToken);
	}

	@Override
	public AuthResult refresh(String refreshToken) {
		if (refreshToken == null) {
			return null;
		}

		var session = cache.refresh(refreshToken, this::findUserById);
		if (session == null) {
			return null;
		}
		SecurityMeters.RENEWED.increment();

		var accessToken = JwtUtil.create(session.sessionId(), session.userId(), session.userName(), session.expiresAt(),
				cache.jwtSecret());

		// a refresh proves nothing about the password: no server signature
		return new AuthResult(session.userId(), accessToken, session.refreshToken(), session.expiresAt(),
				null, null);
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
	 * ended meanwhile, and nobody said so. Whoever keeps a user signed in checks it then ({@link UserRepositoryImpl#sessionStampOf}). Closing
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
		if (persistentToken == null || persistentToken.isBlank()) {
			return null;
		}
		var entry = persistentLogins.find(persistentToken);
		if (entry == null) {
			LOG.debug("Persistent token refused: never given, ended or expired");
			return null;
		}

		var user = fetchUserById(entry.userId());
		// the user is still what it was when the sign-in was proved: a change removes its persistent sign-ins, and one
		// given while the change was being committed is refused here
		if (user == null || !entry.stamp()
				.equals(UserRepositoryImpl.sessionStampOf(entry.userId()))) {
			persistentLogins.remove(persistentToken);
			LOG.info("Persistent token refused: user {} changed, or is gone, since it was given", entry.userId());
			return null;
		}

		var roles = Role.parse(user.roles());
		var session = cache.createSession(user.id(), user.userName(), Role.names(roles));
		if (!sameAsNow(user, fetchUserById(entry.userId()))) {
			cache.endSession(session.sessionId()); // changed meanwhile: the session carries what it was
			return null;
		}
		var accessToken = JwtUtil.create(session.sessionId(), user.id(), user.userName(), session.expiresAt(),
				cache.jwtSecret());

		LOG.info("Auto-login via persistent token for user: {} ({})", user.userName(), user.id());
		return new AuthResult(user.id(), accessToken, session.refreshToken(), session.expiresAt(),
				null, null);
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

	/** The user's login and roles as stored now; {@code null} when there is no such user. */
	private User findUserById(long userId) {
		var pv = ProjectionValues.INSTANCE;
		return rawUserRepo.fetchById(userId, new User()
				.withId(pv.i64)
				.withUserName(pv.str)
				.withRoles(pv.str));
	}

	/**
	 * The user whose login this is, whatever its case and surrounding spaces ({@link LoginKey#of}, unique):
	 * its id, login, verifier and roles; {@code null} when there is no such user.
	 */
	private User findUser(String userName) {
		var row = StoreDSLContext.current()
				.select(EN_USER.ID, EN_USER.USERNAME, EN_USER.PASSWORD, EN_USER.ROLES)
				.from(EN_USER)
				.where(EN_USER.USERNAME_KEY.eq(LoginKey.of(userName)))
				.fetchOne();
		return row == null ? null
				: new User()
						.withId(row.value1())
						.withUserName(row.value2())
						.withPassword(row.value3())
						.withRoles(row.value4());
	}

	/** Whether the user read again is the one a session was made from: the same login, roles and verifier. */
	private static boolean sameAsNow(User then, User now) {
		return now != null && Objects.equals(then.id(), now.id())
				&& Objects.equals(then.userName(), now.userName())
				&& Objects.equals(then.roles(), now.roles())
				&& Objects.equals(then.password(), now.password());
	}

	private static String passwordOf(User user) {
		return user == null ? null : user.password();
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

	private User fetchUserById(Long userId) {
		var pv = ProjectionValues.INSTANCE;
		var prj = new User()
				.withId(pv.i64)
				.withUserName(pv.str)
				.withRoles(pv.str);

		var users = rawUserRepo.fetch(new UserCriteria()
				.withUserId(userId)
				.withProjection(prj), 0, 1);

		return users.isEmpty() ? null : users.get(0);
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
