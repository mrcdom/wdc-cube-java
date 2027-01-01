package br.com.wdc.store.test.security;

import static br.com.wdc.store.persistence.impl.scheme.Tables.EN_PERSISTENT_LOGIN;
import static br.com.wdc.store.persistence.impl.scheme.Tables.EN_USER_SESSION;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.security.PasswordVerifiers;
import br.com.wdc.framework.api.session.SessionResume;
import br.com.wdc.framework.api.session.SessionStructs;
import br.com.wdc.framework.api.session.SessionStructs.SessionToken;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.framework.api.session.SignOut;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserCriteria;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * The persistent sign-in, over REST: a random token the server keeps only as its digest, which signs the user in again
 * while it was given, has not expired or been ended, and the user is still what it was when the sign-in was proved. A
 * sign-out ends it, a copy kept elsewhere included; a change of the user ends them all.
 */
public class PersistentSignInRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private static int persistentSignInsOf(long userId) {
        return StoreDSLContext.BEAN.get()
                .fetchCount(EN_PERSISTENT_LOGIN, EN_PERSISTENT_LOGIN.USERID.eq(userId));
    }

    private static String digestOf(String token) throws Exception {
        return Base64.getEncoder()
                .encodeToString(MessageDigest.getInstance("SHA-256")
                        .digest(token.getBytes(StandardCharsets.UTF_8)));
    }

    private static SignedIn resume(String token) {
        return TestEnvironment.actions(ApiSession.ANONYMOUS).run(new SessionResume()
                .withPersistentToken(new SessionToken(token)))
                .signedIn();
    }

    private static void assertRefused(String token) {
        var e = assertThrows(ApiException.class, () -> resume(token));
        assertTrue(e.code(), e.is(SessionStructs.Error.INVALID_CREDENTIALS));
    }

    @Test
    public void aSignIn_givesARandomToken_andTheServerKeepsOnlyItsDigest() throws Exception {
        var token = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();

        assertNotNull(token);
        assertFalse("a random token, not a JWT whose payload anyone reads: " + token, token.contains("."));
        var kept = StoreDSLContext.BEAN.get()
                .select(EN_PERSISTENT_LOGIN.TOKEN_HASH, EN_PERSISTENT_LOGIN.STAMP)
                .from(EN_PERSISTENT_LOGIN)
                .where(EN_PERSISTENT_LOGIN.USERID.eq(DBReset.JOHN_DOE_ID))
                .fetchOne();
        assertEquals(digestOf(token), kept.value1());
        assertFalse("the token carries nothing of what the user is", token.contains(kept.value2()));
    }

    @Test
    public void theToken_signsTheUserInAgain() {
        var token = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();

        var resumed = resume(token);

        assertEquals(Long.valueOf(DBReset.JOHN_DOE_ID), resumed.user()
                .id());
        assertNull("a resume proves nothing about the password", resumed.serverSignature());
        assertNull("nor gives another persistent token", resumed.persistentToken());
        // and the token stays good for the next run
        assertNotNull(resume(token).accessToken());
    }

    @Test
    public void signingOut_endsThePersistentSignIn_evenForACopyKeptElsewhere() {
        var signedIn = RestSession.signIn("jdoe");
        var copy = signedIn.signedIn()
                .persistentToken();

        signedIn.session()
                .signOut();

        assertEquals(0, persistentSignInsOf(DBReset.JOHN_DOE_ID));
        assertRefused(copy);
    }

    @Test
    public void aSessionResumed_endsItsPersistentSignIn_whenItSignsOut() {
        var token = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();
        var session = new UserSession(TestEnvironment::actions);
        assertNotNull(session.resume(token));

        session.signOut();

        assertRefused(token);
    }

    @Test
    public void aSignOutWithOnlyThePersistentToken_endsIt() {
        var token = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();

        TestEnvironment.actions(ApiSession.ANONYMOUS).run(new SignOut()
                .withPersistentToken(token));

        assertRefused(token);
    }

    @Test
    public void aChangeOfTheUser_endsTheirPersistentSignIns() {
        var first = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();
        var second = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();
        var other = RestSession.signIn("jroe")
                .signedIn()
                .persistentToken();
        assertEquals(2, persistentSignInsOf(DBReset.JOHN_DOE_ID));

        UserRepository.BEAN.get()
                .update(new User()
                        .withId(DBReset.JOHN_DOE_ID)
                        .withPassword(PasswordVerifiers.fromPassword("a-new-one")), null, new User()
                                .withPassword("p"));

        assertEquals(0, persistentSignInsOf(DBReset.JOHN_DOE_ID));
        assertRefused(first);
        assertRefused(second);
        assertNotNull("another user's stay", resume(other).accessToken());
    }

    /** Its sessions and persistent sign-ins refer to the user: they go first, and the user with them. */
    @Test
    public void deletingASignedInUser_removesTheirSessionsAndPersistentSignIns() {
        var signedIn = RestSession.signIn("jdoe")
                .signedIn();
        var other = RestSession.signIn("jroe")
                .signedIn()
                .persistentToken();
        var dsl = StoreDSLContext.BEAN.get();

        var deleted = UserRepository.BEAN.get()
                .delete(new UserCriteria()
                        .withUserId(DBReset.JOHN_DOE_ID));

        assertEquals(1, deleted);
        assertEquals(0, persistentSignInsOf(DBReset.JOHN_DOE_ID));
        assertEquals(0, dsl.fetchCount(EN_USER_SESSION, EN_USER_SESSION.USERID.eq(DBReset.JOHN_DOE_ID)));
        assertRefused(signedIn.persistentToken());
        assertNotNull("another user's stay", resume(other).accessToken());
    }

    @Test
    public void aTokenGivenForWhatTheUserNoLongerIs_isRefused_andForgotten() throws Exception {
        // a token given while a change of the user was being committed: its row outlived the removal
        var token = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();
        StoreDSLContext.BEAN.get()
                .update(EN_PERSISTENT_LOGIN)
                .set(EN_PERSISTENT_LOGIN.STAMP, "what the user was before")
                .where(EN_PERSISTENT_LOGIN.TOKEN_HASH.eq(digestOf(token)))
                .execute();

        assertRefused(token);
        assertEquals(0, persistentSignInsOf(DBReset.JOHN_DOE_ID));
    }

    @Test
    public void anExpiredToken_isRefused_andForgotten() throws Exception {
        var token = RestSession.signIn("jdoe")
                .signedIn()
                .persistentToken();
        StoreDSLContext.BEAN.get()
                .update(EN_PERSISTENT_LOGIN)
                .set(EN_PERSISTENT_LOGIN.EXPIRES_AT, LocalDateTime.now(ZoneOffset.UTC)
                        .minusSeconds(1))
                .where(EN_PERSISTENT_LOGIN.TOKEN_HASH.eq(digestOf(token)))
                .execute();

        assertRefused(token);
        assertEquals(0, persistentSignInsOf(DBReset.JOHN_DOE_ID));
    }

    @Test
    public void aTokenTheServerNeverGave_signsNoOneIn() {
        assertRefused("never-given");
        // nor an access token, which is a JWT of a session
        assertRefused(RestSession.signIn("jdoe")
                .signedIn()
                .accessToken());
    }

}
