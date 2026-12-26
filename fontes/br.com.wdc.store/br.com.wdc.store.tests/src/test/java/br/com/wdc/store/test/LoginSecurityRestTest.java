package br.com.wdc.store.test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.domain.security.ChallengeResult;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.framework.api.security.ScramVerifier;
import br.com.wdc.framework.api.session.SessionStructs;
import br.com.wdc.framework.api.session.SessionQuery;
import br.com.wdc.framework.api.session.SignInChallenge;
import br.com.wdc.framework.api.session.SignInChallenge.UserName;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.persistence.impl.scheme.Tables;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * The SCRAM-SHA-256 sign-in through the session actions, over REST ({@code /api/auth}): the exchange, what a refusal tells (nothing),
 * the single-use nonce bound to its user, the wait after too many failures, and the session each access token is
 * bound to.
 */
public class LoginSecurityRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private final Scram scram = new Scram(new JceCryptoProvider());

    @Test
    public void theSeedStoresVerifiers_andTheClientSignsIn_checkingTheServer() {
        var stored = UserRepository.BEAN.get().fetchById(DBReset.JOHN_DOE_ID, new User()
                .withPassword(ProjectionValues.INSTANCE.str)).password();
        var verifier = ScramVerifier.parse(stored);
        assertNotNull(stored, verifier);
        assertEquals(ScramVerifier.DEFAULT_ITERATIONS, verifier.iterations());

        // UserSession.signIn refuses a server whose signature does not match
        var session = RestSession.signIn("jdoe");
        assertNotNull(session.session().accessToken());
    }

    @Test
    public void theChallengeCarriesTheUsersSaltAndIterations() {
        var stored = ScramVerifier.parse(UserRepository.BEAN.get().fetchById(DBReset.JOHN_DOE_ID, new User()
                .withPassword(ProjectionValues.INSTANCE.str)).password());

        var challenge = challenge("jdoe");
        assertArrayEquals(stored.salt(), Base64.getDecoder().decode(challenge.salt()));
        assertEquals(stored.iterations(), challenge.iterations());
        assertNotEquals("a new nonce each time", challenge.nonce(), challenge("jdoe").nonce());
    }

    @Test
    public void anUnknownUser_getsStableMadeUpParameters() {
        var first = challenge("nobody");
        var second = challenge("nobody");
        assertEquals("the same salt for the same name", first.salt(), second.salt());
        assertEquals(ScramVerifier.DEFAULT_ITERATIONS, first.iterations());
        assertEquals(16, Base64.getDecoder().decode(first.salt()).length);
        assertNotEquals("another name, another salt", first.salt(), challenge("somebody").salt());

        // and the refusal is the same as a wrong password's
        assertEquals(401, login("nobody", "whatever").statusCode());
        assertEquals(401, login("jdoe", "wrong").statusCode());
    }

    @Test
    public void aNonceIsGoodOnce_andForItsUserOnly() throws Exception {
        var challenge = challenge("jdoe");
        var proof = scram.respond("jdoe", "jdoe", challenge.nonce(), challenge.salt(), challenge.iterations()).proof();
        assertEquals(200, post("/api/auth/login", loginJson("jdoe", proof, challenge.nonce())).statusCode());
        assertEquals("used once", 401,
                post("/api/auth/login", loginJson("jdoe", proof, challenge.nonce())).statusCode());

        // A proof jdoe's verifier accepts (jdoe's salt and iterations), on a nonce issued for jroe: only the nonce is
        // wrong, and it alone must refuse the sign-in
        var forJdoe = challenge("jdoe");
        var forJroe = challenge("jroe");
        var onJroesNonce = new ChallengeResult(forJroe.nonce(), forJdoe.salt(),
                forJdoe.iterations(), forJroe.expiresAt());
        var validProof = scram.respond("jdoe", "jdoe", onJroesNonce.nonce(), onJroesNonce.salt(), onJroesNonce.iterations()).proof();
        assertEquals("someone else's nonce", 401,
                post("/api/auth/login", loginJson("jdoe", validProof, forJroe.nonce())).statusCode());
        // and jdoe's own nonce, unused by that attempt, still signs in
        var ownProof = scram.respond("jdoe", "jdoe", forJdoe.nonce(), forJdoe.salt(), forJdoe.iterations()).proof();
        assertEquals(200, post("/api/auth/login", loginJson("jdoe", ownProof, forJdoe.nonce())).statusCode());
    }

    @Test
    public void anExpiredNonce_isRefused_evenWithTheRightProof() throws Exception {
        var challenge = challenge("jdoe");
        // the nonce store keeps UTC
        StoreDSLContext.BEAN.get()
                .update(Tables.EN_AUTH_NONCE)
                .set(Tables.EN_AUTH_NONCE.EXPIRES_AT, LocalDateTime.now(ZoneOffset.UTC)
                        .minusMinutes(1))
                .where(Tables.EN_AUTH_NONCE.NONCE.eq(challenge.nonce()))
                .execute();
        var proof = scram.respond("jdoe", "jdoe", challenge.nonce(), challenge.salt(), challenge.iterations()).proof();
        assertEquals(401, post("/api/auth/login", loginJson("jdoe", proof, challenge.nonce())).statusCode());
    }

    @Test
    public void aWrongPassword_isRefused_andTheServerSeesNoPassword() {
        var session = new UserSession(TestEnvironment::actions);
        var e = assertThrows(ApiException.class, () -> session.signIn("jdoe", "not-jdoe"));
        assertTrue(e.code(), e.is(SessionStructs.Error.INVALID_CREDENTIALS));
        assertFalse(session.isOpen());
    }

    /** A sign-in that succeeds starts the count again: a later mistake is a first one, not the sixth. */
    @Test
    public void aSuccessfulSignIn_clearsTheFailures() {
        for (int i = 0; i < 5; i++) {
            assertEquals(401, login("jroe", "wrong").statusCode());
        }
        assertEquals(200, login("jroe", "jroe").statusCode());

        assertEquals(401, login("jroe", "wrong").statusCode());
        assertEquals("one mistake after a success makes no wait", 200, login("jroe", "jroe").statusCode());
    }

    @Test
    public void afterFiveFailures_theUserMustWait_evenWithTheRightPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertEquals("failure " + (i + 1) + " is free", 401, login("jroe", "wrong").statusCode());
        }
        // the sixth failure starts the wait
        assertEquals(401, login("jroe", "wrong").statusCode());

        var refused = login("jroe", "jroe");
        assertEquals(429, refused.statusCode());
        var retryAfter = Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow());
        assertTrue("about 30 s: " + retryAfter, retryAfter > 0 && retryAfter <= 30);
        assertTrue(refused.body(), refused.body().contains("\"seconds\""));
        assertTrue("the code's own text, never the domain's: " + refused.body(), refused.body()
                .contains("\"" + Api.Error.TOO_MANY_REQUESTS.message() + "\""));

        // a client gets it as the failure, with the wait
        var session = new UserSession(TestEnvironment::actions);
        var e = assertThrows(ApiException.class, () -> session.signIn("jroe", "jroe"));
        assertTrue(e.code(), e.is(Api.Error.TOO_MANY_REQUESTS));
        var seconds = Long.parseLong(e.params().get("seconds"));
        assertTrue("a wait to tell: " + seconds, seconds > 0);

        // another account is not affected
        assertNotNull(RestSession.signIn("jdoe").session().accessToken());
    }

    /** A blank login is no request: 400 {@code api.INVALID_INPUT}, at the challenge and at the login. */
    @Test
    public void aBlankUserName_isAnInvalidInput() throws Exception {
        for (var userName : new String[] { "", "   " }) {
            var challenge = post("/api/auth/challenge", "{\"userName\":\"" + userName + "\"}");
            assertEquals(400, challenge.statusCode());
            assertTrue(challenge.body(), challenge.body()
                    .contains("\"api.INVALID_INPUT\""));

            var login = post("/api/auth/login", loginJson(userName, "AAAA", "AAAA"));
            assertEquals(400, login.statusCode());
            assertTrue(login.body(), login.body()
                    .contains("\"api.INVALID_INPUT\""));
        }
    }

    @Test
    public void thePersistentToken_doesNotOpenTheApi() {
        var persistent = RestSession.signIn("admin")
                .signedIn()
                .persistentToken();
        var asTheToken = TestEnvironment.actions(ApiSession.bearer(persistent));
        var e = assertThrows(ApiException.class, () -> asTheToken.run(new SessionQuery())
                .user());
        assertTrue(e.code(), e.is(Api.Error.SESSION_EXPIRED));

        // and an access token is not a persistent one
        var access = RestSession.signIn("admin").session().accessToken();
        assertNull(AuthenticationService.BEAN.get().loginWithPersistentToken(access));
        assertNotNull(AuthenticationService.BEAN.get().loginWithPersistentToken(persistent));
    }

    // :: Helpers

    private static ChallengeResult challenge(String userName) {
        var challenge = TestEnvironment.actions(ApiSession.ANONYMOUS).run(new SignInChallenge()
                .withUser(new UserName(userName)))
                .challenge();
        return new ChallengeResult(challenge.nonce(), challenge.salt(), challenge.iterations(),
                Instant.parse(challenge.expiresAt()));
    }

    private static String loginJson(String userName, String proof, String nonce) {
        return "{\"userName\":\"" + userName + "\",\"proof\":\"" + proof + "\",\"nonce\":\"" + nonce + "\"}";
    }

    /** A whole sign-in by hand, the answer of the login as it came. */
    private HttpResponse<String> login(String userName, String password) {
        try {
            var challenge = challenge(userName);
            var proof = scram.respond(userName, password, challenge.nonce(), challenge.salt(), challenge.iterations()).proof();
            return post("/api/auth/login", loginJson(userName, proof, challenge.nonce()));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static HttpResponse<String> post(String path, String body) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create(env.baseUrl() + path))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
