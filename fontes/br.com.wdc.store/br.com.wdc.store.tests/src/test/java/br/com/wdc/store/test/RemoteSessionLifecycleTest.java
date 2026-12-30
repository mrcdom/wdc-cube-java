package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.commons.security.ChannelCrypto;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteHosting;
import br.com.wdc.framework.cube.remote.RemoteDataSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteApplicationSupport;
import br.com.wdc.framework.cube.remote.javalin.RemoteHostModule;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.TestEnvironment;
import br.com.wdc.store.view.remote.host.StoreApplicationImpl;

import io.javalin.Javalin;

/**
 * The life of a remote session across its connections, over a real WebSocket: a session is never left held by a
 * connection that is gone, the message it is made from is answered, and a connection that takes it over gets every live
 * view, while the one it replaced is closed with {@code 4004}.
 */
public class RemoteSessionLifecycleTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @org.junit.Rule
    public org.junit.rules.ExternalResource resetDb = new br.com.wdc.store.test.util.ResetDatabaseRule(env);

    private static final Defer CLEAN_UP = new Defer();
    private static RemoteApplicationRegistry<StoreApplicationImpl> registry;
    private static Javalin javalin;
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    /** The host's sessions, told when a user signed out as the bootstrap tells its own. */
    private static RemoteHosting<StoreApplicationImpl> hosting;

    /** Runs at the end of the making of each session, before the host has it. */
    private static volatile Consumer<StoreApplicationImpl> whenMade = app -> {
    };

    @BeforeClass
    public static void startHost() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        hosting = StoreApplicationImpl.newHosting(security)
                .whenMade(app -> whenMade.accept(app));
        registry = hosting.registry();
        // the tabs connect from 127.0.0.1, listed as the proxy in front: its X-Real-IP names the client
        var module = new RemoteHostModule<>(registry, new TrustedProxies(List.of("127.0.0.1")), new String[0]);
        module.start(env.scheduler(), CLEAN_UP);
        javalin = Javalin.create(module::configure)
                .start("127.0.0.1", 0);
    }

    @AfterClass
    public static void stopHost() {
        if (javalin != null) {
            javalin.stop();
        }
        CLEAN_UP.run();
    }

    // :: helpers

    private static String newSessionId() throws Exception {
        var init = HTTP.send(HttpRequest.newBuilder(URI.create(base() + "/api/session/init"))
                .build(), HttpResponse.BodyHandlers.ofString());
        return JsonParser.parseString(init.body())
                .getAsJsonObject()
                .get("appId")
                .getAsString();
    }

    private static String base() {
        return "http://127.0.0.1:" + javalin.port();
    }

    private static Socket open(String appId, String... headers) {
        var listener = new Socket();
        var builder = HTTP.newWebSocketBuilder();
        for (int i = 0; i < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        listener.appId = appId;
        listener.ws = builder
                .buildAsync(URI.create(base().replaceFirst("^http", "ws") + "/dispatcher/" + RemoteAppSecurity.routeOf(appId)), listener)
                .join();
        return listener;
    }

    private static void waitUntil(String what, java.util.function.BooleanSupplier condition) throws Exception {
        var until = System.currentTimeMillis() + 5_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > until) {
                fail("timed out: " + what);
            }
            Thread.sleep(20);
        }
    }

    /** A client's connection: what it receives, in order, and how it closed. */
    private static final class Socket implements WebSocket.Listener {

        WebSocket ws;
        String appId;
        /** The connection's key, once its handshake was answered. */
        final RemoteDataSecurity key = new RemoteDataSecurity();
        final LinkedBlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private final List<CharSequence> parts = new ArrayList<>();

        void send(String json) {
            ws.sendText(json, true)
                    .join();
        }

        /** The handshake; its answer, which on a session that already started carries every view. */
        JsonObject handshake() throws Exception {
            var own = ChannelCrypto.newKeyPair();
            send("{\"requestId\":-1,\"protocol\":3,\"appId\":\"" + appId + "\",\"clientKey\":\""
                    + ChannelCrypto.encodePublicKey(own.getPublic())
                    + "\"}");
            var answer = next(m -> m.has("serverKey"));
            assertNotNull("handshake answered", answer);
            key.useKey(ChannelCrypto.deriveKey(own.getPrivate(), ChannelCrypto.decodePublicKey(answer.get("serverKey")
                    .getAsString()), appId));
            return answer;
        }

        /** The next message that matches, within a few seconds; {@code null} if none came. */
        JsonObject next(Predicate<JsonObject> wanted) throws InterruptedException {
            var until = System.currentTimeMillis() + 5_000;
            while (System.currentTimeMillis() < until) {
                var message = messages.poll(100, TimeUnit.MILLISECONDS);
                if (message != null && wanted.test(message)) {
                    return message;
                }
            }
            return null;
        }

        void close() {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "")
                    .join();
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            parts.add(data);
            if (last) {
                messages.add(JsonParser.parseString(String.join("", parts))
                        .getAsJsonObject());
                parts.clear();
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
            closed.complete(statusCode);
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            closed.completeExceptionally(error);
        }
    }

    // :: tests

    /** The first request of a new page makes the session, and is answered with its id: the client stops waiting. */
    @Test
    public void theRequestASessionIsMadeFrom_isAnswered() throws Exception {
        var appId = newSessionId();
        var tab = open(appId);
        tab.handshake();

        tab.send("{\"requestId\":0,\"event\":[]}");
        var answer = tab.next(m -> m.has("requestId"));
        assertNotNull("the request the session was made from is answered", answer);
        assertEquals(0, answer.get("requestId")
                .getAsInt());
        tab.close();
    }

    /**
     * A second connection of a session opens and closes before its handshake, while the first is attached: it proved no
     * session, and takes nothing. Then the first closes; the session waits its grace for its client, and is let go of
     * after it.
     */
    @Test
    public void aSessionWhoseConnectionsAreAllGone_isLetGoOf() throws Exception {
        var appId = newSessionId();
        var first = open(appId);
        first.handshake();
        first.send("{\"requestId\":0,\"event\":[]}");
        waitUntil("the session is made", () -> registry.get(appId) != null);

        var second = open(appId); // never says anything
        second.close();
        assertNull("the first is not replaced", first.closed.completeOnTimeout(null, 500, TimeUnit.MILLISECONDS)
                .get());
        assertNotNull("and still holds the session", registry.get(appId)
                .getWsSession());

        first.close();
        assertReleasedAfterItsGrace(appId);
    }

    /** A connection that takes a session over is attached by its handshake, and gets every live view. */
    @Test
    public void aConnectionThatTakesTheSessionOver_getsEveryLiveView() throws Exception {
        var appId = newSessionId();
        var first = open(appId);
        first.handshake();
        first.send("{\"requestId\":0,\"event\":[]}");
        assertNotNull(first.next(m -> m.has("scopes")));

        var second = open(appId);
        var redraw = second.handshake();
        assertTrue("the takeover's first write lists every live view", redraw.has("activeViews"));
        assertTrue(redraw.getAsJsonArray("activeViews")
                .size() > 0);
        assertTrue("and draws them again", redraw.has("scopes"));

        var app = registry.get(appId);
        assertNotNull(app);
        assertNotNull("attached to the new connection", app.getWsSession());
        assertEquals("the replaced connection is told so, and closed", 4004, first.closed.get(5, TimeUnit.SECONDS)
                .intValue());
        second.close();
        assertReleasedAfterItsGrace(appId);
    }

    /**
     * A session without a user whose last socket closed waits {@link RemoteApplicationSupport#GRACE_AFTER_DROP} for its
     * client: still here until then, released by the sweep after it.
     */
    private void assertReleasedAfterItsGrace(String appId) throws Exception {
        waitUntil("its life cut to the grace", () -> registry.get(appId)
                .waitsAfterDrop());
        registry.removeExpireds(System.currentTimeMillis());
        assertNotNull("still within its grace", registry.get(appId));

        registry.removeExpireds(System.currentTimeMillis() + RemoteApplicationSupport.GRACE_AFTER_DROP.toMillis() + 1000);
        assertNull("released after it", registry.get(appId));
    }

    /**
     * A page is reloaded while its session is still being made: the new connection takes over before the session is
     * there. Nothing goes out on it ahead of its handshake (the client would take it for the handshake's answer), its
     * handshake waits for the session and is answered with its screen, and what the session had to say, its changes to
     * the client's storage included, comes after it.
     */
    @Test
    public void aSessionMadeWhileItsConnectionIsReplaced_waitsForTheNewHandshake() throws Exception {
        var making = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        whenMade = app -> {
            app.clientPersistentStore()
                    .set("note", "written while the session is made");
            making.countDown();
            try {
                finish.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread()
                        .interrupt();
            }
        };
        try {
            var appId = newSessionId();
            var first = open(appId);
            first.handshake();
            first.send("{\"requestId\":0,\"event\":[]}");
            assertTrue("the session is being made", making.await(5, TimeUnit.SECONDS));

            var second = open(appId);
            assertNull("nothing before the handshake", second.messages.poll(500, TimeUnit.MILLISECONDS));
            var handshake = CompletableFuture.supplyAsync(() -> {
                try {
                    return second.handshake();
                } catch (Exception e) {
                    throw new CompletionException(e);
                }
            });
            assertEquals("its handshake took over", 4004, first.closed.get(5, TimeUnit.SECONDS)
                    .intValue());
            assertThrows("the handshake waits for the session", TimeoutException.class,
                    () -> handshake.get(500, TimeUnit.MILLISECONDS));
            finish.countDown();
            var draw = handshake.get(10, TimeUnit.SECONDS);
            assertTrue("the screen comes with its answer", draw.has("scopes"));
            assertFalse("the storage's changes wait for the key it gives", draw.has("storage"));
            second.send("{\"requestId\":0,\"event\":[]}");
            var next = second.next(m -> m.has("storage"));
            assertNotNull("they come in the answer to the next message", next);
            second.close();
        } finally {
            whenMade = app -> {
            };
            finish.countDown();
        }
    }

    /**
     * A change to the client's storage written to a connection that was going away never reaches the client there. The
     * next connection's bootstrap carries what the client holds, and the session sends the difference: the value the
     * client lacks, the removal of a key the session no longer has. A value the client already holds does not go again,
     * and a message after the bootstrap compares nothing.
     */
    @Test
    public void aChangeWrittenToAConnectionThatWasGoingAway_reachesTheClient_afterItReconnects() throws Exception {
        var appId = newSessionId();
        var first = open(appId);
        first.handshake();
        first.send("{\"requestId\":0,\"event\":[],\"storage\":{\"persistent\":{\"kept\":\""
                + first.key.b64Cipher("same") + "\",\"gone\":\"" + first.key.b64Cipher("old") + "\"}}}");
        assertNotNull(first.next(m -> m.has("scopes")));
        var app = registry.get(appId);

        // Written on the first connection as it went away: taken for a message that never arrives
        var storage = app.getRemote()
                .getClientStorage();
        app.clientPersistentStore()
                .set("note", "written as the connection went away");
        app.clientPersistentStore()
                .remove("gone");
        assertNotNull(storage.takeChanges());

        var second = open(appId);
        second.handshake();
        second.send("{\"requestId\":0,\"event\":[],\"storage\":{\"persistent\":{\"kept\":\""
                + second.key.b64Cipher("same") + "\",\"gone\":\"" + second.key.b64Cipher("old") + "\"}}}");
        var answer = second.next(m -> m.has("storage"));
        assertNotNull("the difference goes to the client", answer);
        var persistent = answer.getAsJsonObject("storage")
                .getAsJsonObject("persistent");
        assertEquals("written as the connection went away", second.key.b64Decipher(persistent.get("note")
                .getAsString()));
        assertTrue("the key the session no longer has is removed", persistent.get("gone")
                .isJsonNull());
        assertTrue("what the client holds does not go again", !persistent.has("kept"));

        second.send("{\"requestId\":1,\"event\":[]}");
        var next = second.next(m -> m.has("requestId") && m.get("requestId")
                .getAsInt() == 1);
        assertNotNull(next);
        assertTrue("a later message compares nothing", !next.has("storage"));
        assertEquals("same", app.clientPersistentStore()
                .get("kept"));
        second.close();
    }

    /**
     * The making of a session fails on its connection's bootstrap (its first navigation failed): the connection is
     * closed with 1011, and the client, reconnecting as after any drop, makes it with its next bootstrap — what it
     * stores included.
     */
    @Test
    public void aSessionThatCouldNotBeMade_closesItsConnection_andTheNextBootstrapMakesIt() throws Exception {
        var failOnce = new java.util.concurrent.atomic.AtomicBoolean(true);
        whenMade = app -> {
            if (failOnce.getAndSet(false)) {
                throw new IllegalStateException("the first making fails");
            }
        };
        try {
            var appId = newSessionId();
            var first = open(appId);
            first.handshake();
            first.send("{\"requestId\":0,\"event\":[]}");
            assertEquals("closed for the client to reconnect", 1011, first.closed.get(5, TimeUnit.SECONDS)
                    .intValue());

            var second = open(appId);
            second.handshake();
            second.send("{\"requestId\":0,\"event\":[],\"storage\":{\"persistent\":{\"kept\":\""
                    + second.key.b64Cipher("client's") + "\"}}}");
            assertNotNull("made, and drawn", second.next(m -> m.has("scopes")));
            assertEquals("client's", registry.get(appId)
                    .clientPersistentStore()
                    .get("kept"));
            second.close();
        } finally {
            whenMade = app -> {
            };
        }
    }

    /**
     * A checked failure the making rethrows as it was (an {@code IOException} of the first navigation) closes the
     * connection with 1011 too, and does not leave the client waiting for an answer.
     */
    @Test
    public void aSessionWhoseMakingThrowsACheckedFailure_closesItsConnectionToo() throws Exception {
        whenMade = app -> ExceptionUtils.rethrow(new java.io.IOException("the database is away"));
        try {
            var appId = newSessionId();
            var first = open(appId);
            first.handshake();
            first.send("{\"requestId\":0,\"event\":[]}");
            assertEquals("closed for the client to reconnect", 1011, first.closed.get(5, TimeUnit.SECONDS)
                    .intValue());
        } finally {
            whenMade = app -> {
            };
        }
    }

    /**
     * A session let go of while its connection stays open is made again from the next message, which carries no
     * storage. That session does not know what the client holds: the next connection's bootstrap gives it the
     * client's values, and removes none of them.
     */
    @Test
    public void aSessionMadeFromAMessageWithNoStorage_takesTheClientsValues_atTheNextBootstrap() throws Exception {
        var appId = newSessionId();
        var first = open(appId);
        first.handshake();
        first.send("{\"requestId\":0,\"event\":[],\"storage\":{\"persistent\":{\"kept\":\""
                + first.key.b64Cipher("client's") + "\"}}}");
        assertNotNull(first.next(m -> m.has("scopes")));
        var released = registry.get(appId);
        released.release();

        first.send("{\"requestId\":1,\"event\":[]}");
        waitUntil("made again", () -> registry.get(appId) != null && registry.get(appId) != released);
        var app = registry.get(appId);
        assertNull("made with no storage", app.clientPersistentStore()
                .get("kept"));

        var second = open(appId);
        second.handshake();
        second.send("{\"requestId\":2,\"event\":[],\"storage\":{\"persistent\":{\"kept\":\""
                + second.key.b64Cipher("client's") + "\"}}}");
        var answer = second.next(m -> m.has("requestId") && m.get("requestId")
                .getAsInt() == 2);
        assertNotNull(answer);
        assertTrue("nothing is removed from the client", !answer.has("storage"));
        assertEquals("client's", app.clientPersistentStore()
                .get("kept"));
        second.close();
    }

    /**
     * The client's address is the one a trusted proxy in front saw ({@code X-Real-IP}), or the connection's own; never
     * what the client wrote in {@code X-Forwarded-For}, to which a proxy only appends.
     */
    @Test
    public void theClientAddress_isNotTheOneTheClientChose() throws Exception {
        assertEquals("with no proxy", "127.0.0.1", clientIpWith("X-Forwarded-For", "203.0.113.9"));
        assertEquals("through a proxy", "198.51.100.7", clientIpWith("X-Forwarded-For", "203.0.113.9, 198.51.100.7",
                "X-Real-IP", "198.51.100.7"));
    }

    private static String clientIpWith(String... headers) throws Exception {
        var appId = newSessionId();
        var tab = open(appId, headers);
        tab.handshake();
        tab.send("{\"requestId\":0,\"event\":[]}");
        assertNotNull("the session is made", tab.next(m -> m.has("requestId")));
        var clientIp = registry.get(appId)
                .getClientIp();
        tab.close();
        return clientIp;
    }

    /** What the bootstrap does when told that a user's sessions may have ended. */
    private static void signOutUser(long userId) {
        hosting.forEachApplication(app -> app.signOutUser(userId));
    }

    /**
     * The sessions of a user ended: the remote view signed in as that user is signed out, as an action of its own, and
     * its page gets the login. A notice about a user whose session still stands leaves the view signed in.
     */
    @Test
    public void aRemoteViewWhoseSessionEnded_isSignedOut_whenTold() throws Exception {
        var appId = newSessionId();
        var tab = open(appId);
        tab.handshake();
        tab.send("{\"requestId\":0,\"event\":[]}");
        waitUntil("the session is made", () -> registry.get(appId) != null);
        var app = registry.get(appId);
        app.getRemote()
                .runAsAction(() -> {
                    var signedIn = app.getSession()
                            .signIn("jdoe", "jdoe");
                    app.startSession(signedIn.user(), null);
                });

        signOutUser(DBReset.JANE_ROE_ID);
        Thread.sleep(200);
        assertNotNull("another user's notice leaves it alone", app.getSubject());

        signOutUser(DBReset.JOHN_DOE_ID);
        Thread.sleep(200);
        assertNotNull("its session still stands: it stays signed in", app.getSubject());

        AuthenticationService.BEAN.get()
                .endSessionsOf(DBReset.JOHN_DOE_ID);
        signOutUser(DBReset.JOHN_DOE_ID);
        waitUntil("signed out", () -> app.getSubject() == null);
        assertNotNull("the page is told", tab.next(m -> m.has("uri") && m.get("uri")
                .getAsString()
                .startsWith("login")));
        tab.close();
    }

    /** Only a signed-in user's session outlives its connection; one signed out, or never signed in, does not. */
    @Test
    public void onlyTheSessionOfASignedInUser_outlivesItsConnection() throws Exception {
        var appId = newSessionId();
        var tab = open(appId);
        tab.handshake();
        tab.send("{\"requestId\":0,\"event\":[]}");
        waitUntil("the session is made", () -> registry.get(appId) != null);
        var app = registry.get(appId);
        assertFalse("nobody signed in", app.keepsSessionWithoutConnection());

        app.getRemote()
                .runAsAction(() -> {
                    var signedIn = app.getSession()
                            .signIn("jdoe", "jdoe");
                    app.startSession(signedIn.user(), null);
                });
        assertTrue(app.keepsSessionWithoutConnection());

        app.getRemote()
                .runAsAction(app::endSession);
        assertFalse("signed out: anonymous again", app.keepsSessionWithoutConnection());
        tab.close();
    }
}
