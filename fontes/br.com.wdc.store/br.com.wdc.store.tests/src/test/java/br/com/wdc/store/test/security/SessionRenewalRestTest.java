package br.com.wdc.store.test.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.session.SessionQuery;
import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionStructs.SessionToken;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.auth.JwtUtil;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * The session over REST: an access token refused as expired is renewed with the refresh token and the call made again,
 * once; one that cannot be renewed fails; signing out spends the refresh token; calls refused together renew once.
 */
public class SessionRenewalRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    /** An access token that expired: the session is renewed and the call repeated once. */
    @Test
    public void anExpiredAccessToken_isRenewedAndTheCallRepeated() throws Exception {
        var session = RestSession.signIn("admin")
                .session();
        var expired = expire(session);
        var renewals = new AtomicInteger();

        SessionUser user = TestEnvironment.actions(counting(session, renewals)).run(new SessionQuery())
                .user();

        assertEquals(DBReset.ADMIN_ID, user.id());
        assertEquals(1, renewals.get());
        assertNotEquals(expired, session.accessToken());
    }

    /** A session that cannot be renewed: the refusal rises, after a single attempt. */
    @Test
    public void aSessionThatCannotBeRenewed_failsOnce() throws Exception {
        var session = RestSession.signIn("admin")
                .session();
        var expired = expire(session);
        session.signOut();
        var renewals = new AtomicInteger();
        var stale = new ApiSession() {
            @Override
            public String accessToken() {
                return expired;
            }

            @Override
            public boolean renew(String refused) {
                renewals.incrementAndGet();
                return session.renew(refused);
            }
        };

        var e = assertThrows(ApiException.class, () -> TestEnvironment.actions(stale).run(new SessionQuery())
                .user());
        assertTrue(e.code(), e.is(Api.Error.SESSION_EXPIRED));
        assertEquals(1, renewals.get());
    }

    /** A sign-in's access token, and a renewal's, expire with the session, to the second. */
    @Test
    public void theAccessToken_expiresWithTheSession() {
        var signedIn = RestSession.signIn("jdoe")
                .signedIn();
        assertEquals(Instant.parse(signedIn.expiresAt())
                .getEpochSecond(), JwtUtil.validate(signedIn.accessToken(), TestEnvironment.JWT_SECRET)
                        .expiresAt()
                        .getEpochSecond());

        var renewed = TestEnvironment.actions(ApiSession.ANONYMOUS).run(new SessionRenew()
                .withRefreshToken(new SessionToken(signedIn.refreshToken())))
                .signedIn();
        assertEquals(Instant.parse(renewed.expiresAt())
                .getEpochSecond(), JwtUtil.validate(renewed.accessToken(), TestEnvironment.JWT_SECRET)
                        .expiresAt()
                        .getEpochSecond());
    }

    /** Signing out ends the session: its refresh token no longer renews it. */
    @Test
    public void signOut_revokesTheRefreshToken() throws Exception {
        var signedIn = RestSession.signIn("jdoe");
        var refreshToken = signedIn.signedIn()
                .refreshToken();
        assertNotNull(refreshToken);

        signedIn.session()
                .signOut();

        assertEquals(401, refresh(refreshToken).statusCode());
    }

    @Test
    public void withoutSigningOut_theRefreshTokenRenews() throws Exception {
        var signedIn = RestSession.signIn("jdoe");

        assertEquals(200, refresh(signedIn.signedIn()
                .refreshToken()).statusCode());
    }

    /**
     * Calls refused together with the same expired token renew the session once: the others find the new token and are
     * made again with it — none renews with the refresh token already spent, and fails.
     */
    @Test
    public void callsRefusedTogether_renewTheSessionOnce() throws Exception {
        for (int round = 0; round < 5; round++) {
            var signedIn = RestSession.signIn("admin");
            var session = signedIn.session();
            var spent = signedIn.signedIn()
                    .refreshToken();
            expire(session);

            var start = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(4)) {
                var calls = new ArrayList<Future<SessionUser>>();
                for (int i = 0; i < 4; i++) {
                    calls.add(pool.submit(() -> {
                        start.await();
                        return session.actions().run(new SessionQuery())
                                .user();
                    }));
                }
                start.countDown();
                for (var call : calls) {
                    assertNotNull(call.get());
                }
            }
            assertTrue("the session stands", session.isOpen());
            assertEquals("renewed once: the first refresh token is spent", 401, refresh(spent).statusCode());
        }
    }

    // -------------------------------------------------------------------------

    /** The session's access token becomes its own, already expired: its next call is refused. */
    private static String expire(UserSession session) throws Exception {
        var expired = expired(session.accessToken());
        var field = UserSession.class.getDeclaredField("accessToken");
        field.setAccessible(true);
        synchronized (session) {
            field.set(session, expired);
        }
        return expired;
    }

    /** The same session's access token, already expired. */
    private static String expired(String accessToken) {
        var claims = JwtUtil.validate(accessToken, TestEnvironment.JWT_SECRET);
        return JwtUtil.create(claims.sessionId(), claims.userId(), claims.userName(), Duration.ofSeconds(-60),
                TestEnvironment.JWT_SECRET);
    }

    private static ApiSession counting(ApiSession session, AtomicInteger renewals) {
        return new ApiSession() {
            @Override
            public String accessToken() {
                return session.accessToken();
            }

            @Override
            public boolean renew(String refused) {
                renewals.incrementAndGet();
                return session.renew(refused);
            }
        };
    }

    private static HttpResponse<String> refresh(String refreshToken) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(env.baseUrl() + "/api/auth/refresh"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"token\":\"" + refreshToken + "\"}"))
                .build();
        try (var http = HttpClient.newHttpClient()) {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
