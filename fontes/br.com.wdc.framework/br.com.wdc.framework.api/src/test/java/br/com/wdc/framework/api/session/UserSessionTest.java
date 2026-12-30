package br.com.wdc.framework.api.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;

import org.junit.BeforeClass;
import org.junit.Test;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.security.CryptoProvider;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.framework.api.session.SignInChallenge.Challenge;

/** The client's side of a session: what it holds, and what it asks the server, at each step of its cycle. */
public class UserSessionTest {

    private static final SessionUser JDOE = new SessionUser(1L, "John Doe", List.of("CUSTOMER"));

    @BeforeClass
    public static void crypto() {
        CryptoProvider.BEAN.compareAndSet(null, new JceCryptoProvider());
    }

    /** The server, scripted: answers each action with what the test gives, and records what it was asked. */
    private static final class Server implements ActionRunner {

        final List<ApiAction<?>> asked = new ArrayList<>();
        private final Function<ApiAction<?>, Object> answer;

        Server(Function<ApiAction<?>, Object> answer) {
            this.answer = answer;
        }

        @SuppressWarnings("unchecked")
        @Override
        public <O> O run(ApiAction<O> action) {
            asked.add(action);
            var answered = answer.apply(action);
            if (answered instanceof RuntimeException failure) {
                throw failure;
            }
            return (O) answered;
        }

        List<SignOut> signOuts() {
            return asked.stream()
                    .filter(SignOut.class::isInstance)
                    .map(SignOut.class::cast)
                    .toList();
        }
    }

    private static SignedIn signedIn(String serverSignature, String persistentToken) {
        return new SignedIn(JDOE, "access-1", "refresh-1", "2026-12-30T12:00:00Z", serverSignature, persistentToken);
    }

    private static Object challengeOr(ApiAction<?> action, Object otherwise) {
        if (action instanceof SignInChallenge) {
            var salt = Base64.getEncoder()
                    .encodeToString(new byte[16]);
            return new SignInChallenge.Outcome(new Challenge("nonce-1", salt, 4096, "2026-12-30T12:01:00Z"),
                    ApiTiming.NONE);
        }
        if (action instanceof SignOut) {
            return new SignOut.Outcome(ApiTiming.NONE);
        }
        return otherwise;
    }

    @Test
    public void aServerThatCannotProveItHoldsTheUsersVerifier_getsNoSession_andTheOneItOpenedIsEnded() {
        var server = new Server(action -> challengeOr(action, new SignIn.Outcome(signedIn(Base64.getEncoder()
                .encodeToString(new byte[32]), "persistent-1"), ApiTiming.NONE)));
        var session = new UserSession(api -> server);

        assertThrows(IllegalStateException.class, () -> session.signIn("jdoe", "secret"));

        assertFalse(session.isOpen());
        assertNull(session.accessToken());
        assertEquals(1, server.signOuts()
                .size());
        assertEquals("refresh-1", server.signOuts()
                .get(0)
                .refreshToken());
        assertEquals("persistent-1", server.signOuts()
                .get(0)
                .persistentToken());
    }

    @Test
    public void aRefusedProof_isNoSignIn_andNothingIsEnded() {
        var server = new Server(action -> challengeOr(action, new ApiException(SessionStructs.Error.INVALID_CREDENTIALS)));
        var session = new UserSession(api -> server);

        var refused = assertThrows(ApiException.class, () -> session.signIn("jdoe", "wrong"));

        assertTrue(refused.is(SessionStructs.Error.INVALID_CREDENTIALS));
        assertFalse(session.isOpen());
        assertTrue(server.signOuts()
                .isEmpty());
    }

    @Test
    public void aPersistentTokenTheServerNoLongerTakes_opensNoSession() {
        var server = new Server(action -> new ApiException(SessionStructs.Error.INVALID_CREDENTIALS));
        var session = new UserSession(api -> server);

        assertNull(session.resume("persistent-1"));

        assertFalse(session.isOpen());
    }

    @Test
    public void aResumedSession_isOpen_withItsTokens() {
        var server = new Server(action -> new SessionResume.Outcome(signedIn(null, null), ApiTiming.NONE));
        var session = new UserSession(api -> server);

        assertEquals(JDOE, session.resume("persistent-1"));

        assertTrue(session.isOpen());
        assertEquals("access-1", session.accessToken());
    }

    @Test
    public void signingOut_tellsTheServerWhichSessionEnds_andForgetsIt_evenIfTheServerCannotBeReached() {
        var reachable = new boolean[] { true };
        var server = new Server(action -> {
            if (action instanceof SignOut && !reachable[0]) {
                return new IllegalStateException("the server cannot be reached");
            }
            return challengeOr(action, new SessionResume.Outcome(signedIn(null, null), ApiTiming.NONE));
        });
        var session = new UserSession(api -> server);
        session.resume("persistent-1");
        reachable[0] = false;

        session.signOut();

        assertFalse(session.isOpen());
        assertNull(session.accessToken());
        assertEquals("refresh-1", server.signOuts()
                .get(0)
                .refreshToken());
        assertEquals("persistent-1", server.signOuts()
                .get(0)
                .persistentToken());
    }

    @Test
    public void onceItsApplicationEnded_theSessionNeitherStartsNorSignsOut() {
        var server = new Server(action -> challengeOr(action, new SessionResume.Outcome(signedIn(null, null),
                ApiTiming.NONE)));
        var session = new UserSession(api -> server);
        session.close();

        assertThrows(IllegalStateException.class, () -> session.resume("persistent-1"));
        session.signOut();

        assertFalse(session.isOpen());
        assertTrue(session.isClosed());
        assertEquals("only the session the resume opened is ended", 1, server.signOuts()
                .size());
        assertNull("the client keeps its token", server.signOuts()
                .get(0)
                .persistentToken());
    }
}
