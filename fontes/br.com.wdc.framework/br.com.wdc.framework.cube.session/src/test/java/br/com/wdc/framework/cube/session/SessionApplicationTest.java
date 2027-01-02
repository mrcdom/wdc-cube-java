package br.com.wdc.framework.cube.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.Test;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.session.SessionQuery;
import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionResume;
import br.com.wdc.framework.api.session.SessionStructs;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.framework.api.session.SignOut;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.EmptyScope;

/** The cycle of a session: what the application keeps, what the client keeps, what the server is told, the hooks. */
public class SessionApplicationTest {

    static final String TOKEN_KEY = "auth.token";
    static final SessionUser JDOE = new SessionUser(1L, "John Doe", List.of("CUSTOMER"));

    static final class Root extends AbstractCubePresenter<App, EmptyScope> {
        Root(App app) {
            super(app, new EmptyScope());
        }
    }

    static final CubePlace ROOT = CubePlace.root("root", Root::new);

    /** The server: answers a resume with the user, or refuses it; counts the sign-outs. */
    static final class Server implements ActionRunner {
        boolean tokenGood = true;
        /** Whether the server no longer takes the session: every action is refused as expired. */
        boolean expired;
        final List<String> calls = new ArrayList<>();
        /** The persistent sign-ins a sign-out ended. */
        final List<String> persistentEnded = new ArrayList<>();

        @SuppressWarnings("unchecked")
        @Override
        public <O> O run(ApiAction<O> action) {
            calls.add(action.getClass()
                    .getSimpleName());
            if (expired) {
                throw new ApiException(Api.Error.SESSION_EXPIRED);
            }
            if (action instanceof SessionResume) {
                if (!tokenGood) {
                    throw new ApiException(SessionStructs.Error.INVALID_CREDENTIALS);
                }
                return (O) new SessionResume.Outcome(new SignedIn(JDOE, "access", "refresh", "2026-12-26T12:00:00Z",
                        null, null), ApiTiming.NONE);
            }
            if (action instanceof SessionRenew) {
                return (O) new SessionRenew.Outcome(new SignedIn(JDOE, "access2", "refresh2", "2026-12-26T12:10:00Z",
                        null, null), ApiTiming.NONE);
            }
            if (action instanceof SignOut signOut) {
                if (signOut.persistentToken() != null) {
                    persistentEnded.add(signOut.persistentToken());
                }
                return (O) new SignOut.Outcome(ApiTiming.NONE);
            }
            throw new AssertionError("unexpected " + action);
        }
    }

    static final class App extends SessionApplication {
        final List<String> hooks = new ArrayList<>();
        /** What the application was told nobody handled. */
        final List<Throwable> alerts = new ArrayList<>();
        /** What {@link #sessionEnded} fails with, when it does. */
        RuntimeException endedFails;
        /** What {@link #userRenewed} fails with, when it does. */
        RuntimeException renewedFails;
        /** Whether the application ends from its own hook, as a host that releases it while the session starts. */
        boolean releasedWhenStarted;

        App(Server server) {
            this(server, new AtomicReference<>());
        }

        App(Server server, AtomicReference<Supplier<Clock>> clockGiven) {
            super(List.of(ROOT), TOKEN_KEY, (api, address, locale, clock) -> {
                clockGiven.set(clock);
                return server;
            });
        }

        @Override
        public String getClientAddress() {
            return null;
        }

        @Override
        public void updateHistory() {
            // nothing
        }

        @Override
        protected void sessionStarted(SessionUser user) {
            hooks.add("started " + user.name());
            if (releasedWhenStarted) {
                release();
            }
        }

        @Override
        protected void sessionEnded(SessionEnd how) {
            hooks.add("ended " + how + (user() == null ? "" : " with a user"));
            if (endedFails != null) {
                throw endedFails;
            }
        }

        @Override
        public void alertUnexpectedError(Log logger, String message, Throwable error) {
            alerts.add(error);
        }

        @Override
        protected void userRenewed(SessionUser user) {
            hooks.add("renewed " + user.name());
            if (renewedFails != null) {
                throw renewedFails;
            }
        }

        String token() {
            return clientPersistentStore().secure()
                    .get(TOKEN_KEY);
        }
    }

    @Test
    public void theRunnerOfTheActions_getsTheApplicationsClock() {
        var given = new AtomicReference<Supplier<Clock>>();
        var app = new App(new Server(), given);
        var fixed = Clock.fixed(Instant.parse("2026-01-15T12:00:00Z"), ZoneOffset.UTC);

        app.setClock(fixed);

        assertEquals("asked at each call: the clock fixed after the runner was made", fixed.instant(), given.get()
                .get()
                .instant());
    }

    @Test
    public void aSignIn_keepsTheUserAndTheToken_andTellsTheApplication() {
        var app = new App(new Server());

        app.startSession(JDOE, "persistent");

        assertSame(JDOE, app.user());
        assertEquals("persistent", app.token());
        assertEquals(List.of("started John Doe"), app.hooks);
    }

    @Test
    public void theNextRun_resumesWithTheToken_once() {
        var server = new Server();
        var app = new App(server);
        app.clientPersistentStore()
                .secure()
                .set(TOKEN_KEY, "persistent");

        app.resumeSession();
        app.resumeSession();

        assertEquals(JDOE, app.user());
        assertEquals(List.of("SessionResume"), server.calls);
        assertEquals(List.of("started John Doe"), app.hooks);
        assertEquals("persistent", app.token());
    }

    @Test
    public void aTokenNoLongerGood_isForgotten_andNoOneSignsIn() {
        var server = new Server();
        server.tokenGood = false;
        var app = new App(server);
        app.clientPersistentStore()
                .secure()
                .set(TOKEN_KEY, "stale");

        app.resumeSession();

        assertNull(app.user());
        assertNull(app.token());
        assertEquals(List.of(), app.hooks);
    }

    @Test
    public void signingOut_forgetsTheUserAndTheToken_andTellsTheServer() {
        var server = new Server();
        var app = new App(server);
        app.clientPersistentStore()
                .secure()
                .set(TOKEN_KEY, "persistent");
        app.resumeSession();

        app.endSession();

        assertNull(app.user());
        assertNull(app.token());
        assertEquals(List.of("started John Doe", "ended SIGNED_OUT"), app.hooks);
        assertEquals(List.of("SessionResume", "SignOut"), server.calls);
    }

    @Test
    public void aLostSession_endsOnce_andWithoutAUserNothingHappens() {
        var app = new App(new Server());
        app.sessionLost();
        app.startSession(JDOE, "persistent");

        app.sessionLost();
        app.sessionLost();

        assertNull(app.token());
        assertEquals(List.of("started John Doe", "ended LOST"), app.hooks);
    }

    @Test
    public void anEndedSession_refusedAnAction_isLost() {
        var app = new App(new Server());
        app.startSession(JDOE, "persistent");

        var ended = app.endedTheSession(new RuntimeException(new ApiException(Api.Error.SESSION_EXPIRED)));
        var other = app.endedTheSession(new ApiException(Api.Error.NOT_FOUND));

        assertEquals(true, ended);
        assertEquals(false, other);
        assertEquals(List.of("started John Doe", "ended LOST"), app.hooks);
    }

    @Test
    public void aSignInThatComesOnceTheApplicationEnded_keepsNothing_andEndsItsPersistentSignIn() {
        var server = new Server();
        var app = new App(server);
        app.release();

        app.startSession(JDOE, "persistent");

        assertNull(app.user());
        assertNull(app.token());
        assertEquals("the application ended: no one hears of it", List.of(), app.hooks);
        assertEquals(List.of("persistent"), server.persistentEnded);
    }

    @Test
    public void anApplicationReleasedWhileItsSessionStarts_undoesTheSignIn_andEndsItsPersistentSignIn() {
        var server = new Server();
        var app = new App(server);
        app.releasedWhenStarted = true;

        app.startSession(JDOE, "persistent");

        assertNull(app.user());
        assertNull(app.token());
        assertEquals(List.of("started John Doe", "ended UNDONE"), app.hooks);
        assertEquals(List.of("persistent"), server.persistentEnded);
    }

    @Test
    public void aResumeThatComesOnceTheApplicationEnded_leavesTheTokenTheClientKeeps() {
        var server = new Server();
        var app = new App(server);
        app.startSession(JDOE, "persistent");
        app.release();

        app.startSession(JDOE, null);

        assertEquals("persistent", app.token());
        assertEquals(List.of(), server.persistentEnded);
    }

    @Test
    public void onceTheApplicationEnded_anUndoneSignIn_keepsWhatTheClientKeeps() {
        var server = new Server();
        var app = new App(server);
        app.startSession(JDOE, "persistent");

        app.release();
        app.undoSignIn();

        assertNull(app.user());
        assertEquals("persistent", app.token());
        assertEquals("the application ended: no one hears of it", List.of("started John Doe"), app.hooks);
    }

    /** No presenter has to remember it: the runner the application hands out loses the session itself. */
    @Test
    public void anActionRefusedAsExpired_losesTheSession_beforeThePresenterSeesTheRefusal() {
        var server = new Server();
        var app = new App(server);
        app.startSession(JDOE, "persistent");
        server.expired = true;

        var refused = assertThrows(ApiException.class, () -> app.actions()
                .run(new SessionQuery()));

        assertEquals(true, refused.is(Api.Error.SESSION_EXPIRED));
        assertNull(app.user());
        assertNull(app.token());
        assertEquals(List.of("started John Doe", "ended LOST"), app.hooks);
    }

    /** The login that could not open is the application's to tell; the caller asked something else. */
    @Test
    public void aHookThatFails_isTold_andTheCallerIsStillAnsweredTheRefusal() {
        var server = new Server();
        var app = new App(server);
        app.startSession(JDOE, "persistent");
        server.expired = true;
        app.endedFails = new IllegalStateException("the login could not open");

        var refused = assertThrows(ApiException.class, () -> app.actions()
                .run(new SessionQuery()));

        assertEquals(true, refused.is(Api.Error.SESSION_EXPIRED));
        assertNull(app.user());
        assertEquals(List.of(app.endedFails), app.alerts);
    }

    /** The renewal went through: the action that needed it goes on with the new token. */
    @Test
    public void aRenewalWhoseHookFails_isARenewal_andTheFailureIsTold() {
        var app = new App(new Server());
        app.clientPersistentStore()
                .secure()
                .set(TOKEN_KEY, "persistent");
        app.resumeSession();
        app.renewedFails = new IllegalStateException("the menu could not be drawn");

        assertEquals(true, app.getSession()
                .renew("access"));

        assertEquals("access2", app.getSession()
                .accessToken());
        assertEquals(List.of("started John Doe", "renewed John Doe"), app.hooks);
        assertEquals(List.of(app.renewedFails), app.alerts);
    }

    /** A public action goes without the session: its refusal says nothing of it. */
    @Test
    public void aPublicActionRefusedAsExpired_leavesTheSession() {
        var server = new Server();
        var app = new App(server);
        app.startSession(JDOE, "persistent");
        server.expired = true;

        assertThrows(ApiException.class, () -> app.actions()
                .run(new SessionResume()));

        assertEquals(JDOE, app.user());
        assertEquals(List.of("started John Doe"), app.hooks);
    }
}
