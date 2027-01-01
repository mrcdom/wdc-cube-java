package br.com.wdc.store.test.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.domain.security.AuthResult;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserCriteria;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.persistence.impl.StoreRepositoryBootstrap;
import br.com.wdc.store.persistence.impl.scheme.Tables;
import br.com.wdc.framework.auth.AuthenticationServiceImpl;
import br.com.wdc.framework.auth.SessionEvents;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * Two backend instances on one database: a session made on one is known to the other (read once from the database),
 * a challenge from one is answered on the other, and a session changed on one — renewed, signed out — stops being
 * answered from the other's memory once it is told, or once it may have missed being told.
 */
public class SessionsAcrossInstancesTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private static final String SECRET = "sessions-across-instances-secret";

    /** The instances' notices, delivered at once to every other instance. */
    private static final class Bus {

        private final List<Member> members = new CopyOnWriteArrayList<>();

        SessionEvents join() {
            var member = new Member();
            members.add(member);
            return member;
        }

        void missedNotices() {
            members.forEach(m -> m.onMissed.run());
        }

        private final class Member implements SessionEvents {

            Consumer<String> onChanged = id -> {
            };
            Runnable onMissed = () -> {
            };

            @Override
            public void sessionChanged(String sessionId) {
                for (var other : members) {
                    if (other != this) {
                        other.onChanged.accept(sessionId);
                    }
                }
            }

            @Override
            public void listen(Consumer<String> onChanged, Runnable onMissed) {
                this.onChanged = onChanged;
                this.onMissed = onMissed;
            }
        }
    }

    private final Bus bus = new Bus();
    private final AuthenticationServiceImpl a = instance(bus.join());
    private final AuthenticationServiceImpl b = instance(bus.join());
    private final Scram scram = new Scram(new JceCryptoProvider());

    private static AuthenticationServiceImpl instance(SessionEvents events) {
        return new AuthenticationServiceImpl(StoreRepositoryBootstrap.authSettings(SECRET, env.scheduler())
                .withEvents(events));
    }

    /** The challenge from {@code asked}, the answer to {@code answered}. */
    private AuthResult signIn(AuthenticationServiceImpl asked, AuthenticationServiceImpl answered) {
        var challenge = asked.challenge("jdoe");
        var response = scram.respond("jdoe", "jdoe", challenge.nonce(), challenge.salt(), challenge.iterations());
        return answered.login("jdoe", response.proof(), challenge.nonce(), false);
    }

    /** A challenge's nonce is 24 random bytes in Base64 URL without padding: 32 characters, a new one each time. */
    @Test
    public void aChallengesNonce_is24RandomBytesInBase64Url() {
        var first = a.challenge("jdoe")
                .nonce();
        var second = a.challenge("jdoe")
                .nonce();

        assertTrue(first, first.matches("[A-Za-z0-9_-]{32}"));
        assertNotEquals(first, second);
    }

    @Test
    public void aChallengeFromOne_isAnsweredOnTheOther_once() {
        var challenge = a.challenge("jdoe");
        var response = scram.respond("jdoe", "jdoe", challenge.nonce(), challenge.salt(), challenge.iterations());

        assertNotNull(b.login("jdoe", response.proof(), challenge.nonce(), false));
        assertNull("the nonce is used up, on every instance", a.login("jdoe", response.proof(), challenge.nonce(), false));
    }

    @Test
    public void aSessionMadeOnOne_isKnownToTheOther() {
        var signedIn = signIn(a, a);

        var onA = a.resolveToken(signedIn.accessToken());
        var onB = b.resolveToken(signedIn.accessToken());
        assertNotNull(onB);
        assertEquals(onA.userId(), onB.userId());
        assertEquals(onA.roles(), onB.roles());
        assertEquals(onA.userName(), onB.userName());
        assertSame("held once read", onB, b.resolveToken(signedIn.accessToken()));
    }

    @Test
    public void aSessionSignedOutOnOne_isRefusedByTheOther() {
        var signedIn = signIn(a, a);
        assertNotNull(b.resolveToken(signedIn.accessToken()));

        a.logout(signedIn.refreshToken(), null);

        assertNull(a.resolveToken(signedIn.accessToken()));
        assertNull("told, b drops its copy", b.resolveToken(signedIn.accessToken()));
    }

    @Test
    public void aSessionRenewedOnOne_isTheRenewedOneOnTheOther_andTheOldRefreshTokenIsSpent() {
        var signedIn = signIn(a, a);
        var before = b.resolveToken(signedIn.accessToken());

        var renewed = a.refresh(signedIn.refreshToken());
        assertNotNull(renewed);
        assertNotEquals(signedIn.refreshToken(), renewed.refreshToken());

        var after = b.resolveToken(renewed.accessToken());
        assertNotSame("told, b reads the renewed one", before, after);
        assertEquals(before.userId(), after.userId());
        assertNull("spent: renewed once, on whichever instance", b.refresh(signedIn.refreshToken()));
        assertNotNull("the new one renews on the other instance", b.refresh(renewed.refreshToken()));
    }

    /** A notice that fails to go out is a notice missed: the renewal stands, and the new refresh token is the one. */
    @Test
    public void aRenewal_standsWhenItsNoticeFails() {
        var failing = instance(new SessionEvents() {
            @Override
            public void sessionChanged(String sessionId) {
                throw new IllegalStateException("the mesh is down");
            }

            @Override
            public void listen(Consumer<String> onChanged, Runnable onMissed) {
                // nothing comes
            }
        });
        var signedIn = signIn(failing, failing);

        var renewed = failing.refresh(signedIn.refreshToken());
        assertNotNull("renewed, though nobody was told", renewed);
        assertNotNull(failing.resolveToken(renewed.accessToken()));
        assertNull("spent", failing.refresh(signedIn.refreshToken()));
    }

    @Test
    public void afterMissedNotices_noCopyIsTrusted() {
        var untold = new Bus();
        var c = instance(untold.join());
        var d = instance(untold.join());
        var signedIn = signIn(c, c);
        assertNotNull(d.resolveToken(signedIn.accessToken()));

        // signed out on an instance that tells no one: d still answers from its copy
        instance(SessionEvents.NONE).logout(signedIn.refreshToken(), null);
        assertNotNull(d.resolveToken(signedIn.accessToken()));

        untold.missedNotices();
        assertNull("read again from the database, where it ended", d.resolveToken(signedIn.accessToken()));
    }

    /**
     * A refresh token replayed on another instance that holds the session and was told nothing: the database's
     * conditional renewal is what spends the token, not the instances' copies.
     */
    @Test
    public void aRefreshTokenReplayed_onAnInstanceThatWasNotTold_isSpentAlready() {
        var c = instance(SessionEvents.NONE);
        var d = instance(SessionEvents.NONE);
        var signedIn = signIn(c, c);
        assertNotNull(d.resolveToken(signedIn.accessToken()));

        assertNotNull(c.refresh(signedIn.refreshToken()));
        assertNull("renewed once, whatever d holds", d.refresh(signedIn.refreshToken()));
    }

    /** An instance that never saw the session (restarted, or routed elsewhere) renews it from the database. */
    @Test
    public void aSession_isRenewedByAnInstanceThatNeverHeldIt() {
        var signedIn = signIn(a, a);
        var fresh = instance(SessionEvents.NONE);
        assertNotNull(fresh.refresh(signedIn.refreshToken()));
    }

    /** A logout with a refresh token already spent — renewed elsewhere — does not end the session that goes on. */
    @Test
    public void aLogoutWithASpentRefreshToken_leavesTheSessionLive() {
        var c = instance(SessionEvents.NONE);
        var d = instance(SessionEvents.NONE);
        var signedIn = signIn(c, c);
        assertNotNull(d.resolveToken(signedIn.accessToken())); // d holds the copy with the first refresh token

        var renewed = c.refresh(signedIn.refreshToken());
        d.logout(signedIn.refreshToken(), null);

        assertNotNull("the renewed session goes on", c.resolveToken(renewed.accessToken()));
        assertNotNull(instance(SessionEvents.NONE).refresh(renewed.refreshToken()));
    }

    /** A change of the roles through the repository ends the user's sessions: nothing renews. */
    @Test
    public void aChangeOfTheRoles_endsTheSessions() {
        var signedIn = signIn(a, a);
        UserRepository.BEAN.get()
                .update(new User()
                        .withId(DBReset.JOHN_DOE_ID)
                        .withRoles("MANAGER"));

        assertNull(instance(SessionEvents.NONE).resolveToken(signedIn.accessToken()));
        assertNull(a.refresh(signedIn.refreshToken()));
    }

    /** A renewal carries the roles the user has now, even when the row changed past the repository. */
    @Test
    public void aRenewal_carriesTheUsersRolesAsTheyAreNow() {
        var signedIn = signIn(a, a);
        StoreDSLContext.BEAN.get()
                .update(Tables.EN_USER)
                .set(Tables.EN_USER.ROLES, "MANAGER")
                .where(Tables.EN_USER.ID.eq(DBReset.JOHN_DOE_ID))
                .execute();

        var renewed = a.refresh(signedIn.refreshToken());
        assertEquals(Set.of("MANAGER"), a.resolveToken(renewed.accessToken())
                .roles());
    }

    /**
     * The renewal stores the login and the roles it read, under the same session id: an instance that reads the
     * session from the database gets them, not the ones signed in with.
     */
    @Test
    public void aRenewedSessionReadFromTheDatabase_hasTheLoginAndRolesTheRenewalRead() {
        var signedIn = signIn(a, a);
        StoreDSLContext.BEAN.get()
                .update(Tables.EN_USER)
                .set(Tables.EN_USER.ROLES, "MANAGER")
                .set(Tables.EN_USER.USERNAME, "jdoe2")
                .where(Tables.EN_USER.ID.eq(DBReset.JOHN_DOE_ID))
                .execute();

        var renewed = a.refresh(signedIn.refreshToken());
        var read = instance(SessionEvents.NONE).resolveToken(renewed.accessToken());

        assertNotNull("the session the renewal kept, read from the database", read);
        assertEquals(DBReset.JOHN_DOE_ID, read.userId());
        assertEquals("jdoe2", read.userName());
        assertEquals(Set.of("MANAGER"), read.roles());
    }

    /** A user who no longer exists renews nothing, and the session ends. */
    @Test
    public void aDeletedUser_renewsNothing() {
        var signedIn = signIn(a, a);
        UserRepository.BEAN.get()
                .delete(new UserCriteria()
                        .withUserId(DBReset.JOHN_DOE_ID));

        assertNull(a.refresh(signedIn.refreshToken()));
        assertNull(b.resolveToken(signedIn.accessToken()));
    }

    /** Ending a user's sessions ends them on every instance. */
    @Test
    public void endingAUsersSessions_endsThemEverywhere() {
        var one = signIn(a, a);
        var two = signIn(b, b);
        assertNotNull(a.resolveToken(two.accessToken()));

        a.endSessionsOf(DBReset.JOHN_DOE_ID);

        assertNull(a.resolveToken(one.accessToken()));
        assertNull("told, b drops its copies", b.resolveToken(two.accessToken()));
        assertNull(b.resolveToken(one.accessToken()));
    }

    /**
     * Inside the transaction that ends a user's sessions, their rows are deleted only at the commit: a request on
     * another instance that reads one meanwhile holds it again. Once committed, it is let go of everywhere.
     */
    @Test
    public void sessionsEndedInsideATransaction_areNotKeptByAReadBeforeTheCommit() throws Exception {
        var one = signIn(a, a);

        br.com.wdc.store.domain.StoreTransactions.BEAN.get()
                .required(tx -> {
                    a.endSessionsOf(DBReset.JOHN_DOE_ID);
                    // another request, on its own connection, before the commit: the row is still there for it
                    assertNotNull(onAnotherThread(() -> b.resolveToken(one.accessToken())));
                });

        assertNull("let go of at the commit", b.resolveToken(one.accessToken()));
        assertNull(a.resolveToken(one.accessToken()));
    }

    /**
     * A sign-in while the change that ends the user's sessions is not committed reads the user as it was: its session
     * ends at the commit too.
     */
    @Test
    public void aSignInBeforeTheCommit_endsWithTheOthers() throws Exception {
        var during = new java.util.concurrent.atomic.AtomicReference<AuthResult>();

        br.com.wdc.store.domain.StoreTransactions.BEAN.get()
                .required(tx -> {
                    a.endSessionsOf(DBReset.JOHN_DOE_ID);
                    during.set(onAnotherThread(() -> signIn(b, b)));
                });

        assertNotNull(during.get());
        assertNull(b.resolveToken(during.get()
                .accessToken()));
        assertNull(a.resolveToken(during.get()
                .accessToken()));
    }

    /** Runs on another thread — another request, on its own connection — and returns what it returned. */
    private static <T> T onAnotherThread(java.util.concurrent.Callable<T> task) {
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            return executor.submit(task)
                    .get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
