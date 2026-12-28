package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteDataSecurity;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;
import br.com.wdc.framework.cube.remote.WebSocketConnection;

/** What a connection does while another takes its session over, or closes it, and what goes before a session's answer. */
public class ConnectionRaceTest {

    private static final String HANDSHAKE = "{\"requestId\": -1, \"clientKey\": \"$clientKey\", \"appId\": \"$appId\", \"protocol\": 3}";

    private static String handshake(String appId) {
        return HostConformanceTest.withClientKey(JsonParser.parseString(HANDSHAKE), appId)
                .toString();
    }

    /** A connection that runs {@code hook} once, the next time its id is asked after it is armed. */
    private static final class HookedConnection implements WebSocketConnection {

        final String id = UUID.randomUUID()
                .toString();
        final List<String> sent = new ArrayList<>();
        volatile Runnable hook;

        @Override
        public String id() {
            var once = this.hook;
            this.hook = null;
            if (once != null) {
                once.run();
            }
            return this.id;
        }

        @Override
        public synchronized void sendText(String text) {
            this.sent.add(text);
        }

        @Override
        public void close(int code, String reason) {
            // the test reads what was sent
        }
    }

    @Test
    public void anInvalidKeyOnAConnectionReplacedMeanwhile_leavesTheCurrentConnectionsKey() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var dispatcher = new RemoteDispatcher(registry);
        var appId = security.newSessionId();
        var first = new HookedConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), first);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), first, handshake(appId));
        dispatcher.received(RemoteAppSecurity.routeOf(appId), first, "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}");
        var app = registry.get(appId);
        try {
            var current = new HostConformanceTest.FakeConnection();
            // the newer connection takes the session over, and agrees on its key, just after the first one's message
            // was found current
            first.hook = () -> {
                dispatcher.connected(RemoteAppSecurity.routeOf(appId), current);
                dispatcher.received(RemoteAppSecurity.routeOf(appId), current, handshake(appId));
            };

            dispatcher.received(RemoteAppSecurity.routeOf(appId), first, "{\"requestId\": 1, \"clientKey\": \"not a key\", \"appId\": \"" + appId + "\", \"protocol\": 3}");

            assertTrue("the current connection still deciphers", app.getDataSecurity()
                    .hasKey());
        } finally {
            app.release();
        }
    }

    @Test
    public void aCloseDuringTheAnswerToANewSessionsHandshake_doesNotWaitForIt() throws Exception {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var dispatcher = new RemoteDispatcher(registry);
        var appId = security.newSessionId();
        var writing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var slow = new HostConformanceTest.FakeConnection() {
            @Override
            public void sendText(String text) {
                writing.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread()
                            .interrupt();
                }
                super.sendText(text);
            }
        };
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), slow);
        var answering = Thread.ofVirtual()
                .start(() -> dispatcher.received(RemoteAppSecurity.routeOf(appId), slow, handshake(appId)));
        try {
            assertTrue(writing.await(5, TimeUnit.SECONDS));

            var closing = Thread.ofVirtual()
                    .start(() -> dispatcher.closed(RemoteAppSecurity.routeOf(appId), slow));
            closing.join(2_000);

            assertTrue("the close went while the answer was still being written", !closing.isAlive());
        } finally {
            release.countDown();
            answering.join(5_000);
        }
    }

    /**
     * A page reconnects while the session writes to its old connection: the takeover closes the old socket, the write
     * fails on it, and the transport tells the close on the writing thread, which holds the session's locks. The new
     * connection's handshake waits for those locks holding none of its own, so the close goes, the write ends and the
     * handshake is answered.
     */
    @Test
    public void aWriteThatFailsOnTheReplacedConnection_letsTheNewHandshakeThrough() throws Exception {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var dispatcher = new RemoteDispatcher(registry);
        var appId = security.newSessionId();
        var route = RemoteAppSecurity.routeOf(appId);
        var armed = new java.util.concurrent.atomic.AtomicBoolean();
        var writing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var old = new HostConformanceTest.FakeConnection() {
            @Override
            public void sendText(String text) {
                if (!armed.compareAndSet(true, false)) {
                    super.sendText(text);
                    return;
                }
                writing.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread()
                            .interrupt();
                }
                // as Jetty does: the send fails on the closed socket, and its close is told on this thread
                dispatcher.closed(route, this);
                throw new java.io.UncheckedIOException(new java.io.IOException("The WebSocket is closed"));
            }
        };
        dispatcher.connected(route, old);
        dispatcher.received(route, old, handshake(appId));
        dispatcher.received(route, old, "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}");
        var app = registry.get(appId);
        assertNotNull(app);
        var current = new HostConformanceTest.FakeConnection();
        Thread answering = null;
        Thread reconnecting = null;
        try {
            armed.set(true);
            answering = Thread.ofVirtual()
                    .start(() -> dispatcher.received(route, old, "{\"requestId\": 1, \"event\": [\"7b32e816a191:0:2\"]}"));
            assertTrue("the old connection is being written", writing.await(5, TimeUnit.SECONDS));

            reconnecting = Thread.ofVirtual()
                    .start(() -> {
                        dispatcher.connected(route, current);
                        dispatcher.received(route, current, handshake(appId));
                    });
            reconnecting.join(300);
            release.countDown();

            reconnecting.join(5_000);
            answering.join(5_000);
            assertFalse("the new handshake is not stuck", reconnecting.isAlive());
            assertFalse("nor the write that failed", answering.isAlive());
            assertTrue("the new connection got the handshake's answer", current.sent.stream()
                    .anyMatch(m -> m.contains("serverKey")));
        } finally {
            release.countDown();
            app.release();
        }
    }

    @Test
    public void aChangeBeforeTheAnswerThatMakesASession_goesWithTheAnswer_notBeforeIt() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var appId = security.newSessionId();
        var request = new HashMap<String, Object>();
        request.put("requestId", 0.0);
        request.put("storage", new HashMap<String, Object>());
        var creation = new HashMap<String, Object>(request);
        creation.put(RemoteDataSecurity.CHANNEL_KEY, new byte[32]);
        var connection = new HostConformanceTest.FakeConnection();
        // as the dispatcher makes a session from a message: made, then attached, then answered
        var app = registry.getOrCreate(appId, creation);
        try {
            app.getRemote()
                    .attach(connection, new byte[32]);

            app.flushDirtyViews();
            assertEquals("nothing goes before the answer that makes the session", List.of(), connection.sent);

            app.sendCreationResponse(request, false);
            assertEquals(1, connection.sent.size());
            assertTrue(connection.sent.get(0), connection.sent.get(0)
                    .contains("\"requestId\":0"));
            assertTrue("the answer takes the screen", connection.sent.get(0)
                    .contains("c0ffee000001"));
        } finally {
            app.release();
        }
    }

    @Test
    public void aChangeOfTheClientsStorageAlone_goesWithTheNextFlush() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var appId = security.newSessionId();
        var request = new HashMap<String, Object>();
        request.put("requestId", 0.0);
        request.put("storage", new HashMap<String, Object>());
        var creation = new HashMap<String, Object>(request);
        creation.put(RemoteDataSecurity.CHANNEL_KEY, new byte[32]);
        var connection = new HostConformanceTest.FakeConnection();
        var app = registry.getOrCreate(appId, creation);
        try {
            app.getRemote()
                    .attach(connection, new byte[32]);
            app.sendCreationResponse(request, false);
            connection.sent.clear();
            app.dirtyQueued()
                    .set(false);

            app.getRemote()
                    .getClientStorage()
                    .persistent()
                    .set("theme", "dark");
            assertTrue("the change asks for a flush", app.dirtyQueued()
                    .get());

            app.flushDirtyViews();
            assertEquals(1, connection.sent.size());
            assertTrue(connection.sent.get(0), connection.sent.get(0)
                    .contains("\"storage\""));
        } finally {
            app.release();
        }
    }

    @Test
    public void aHandshakeToASessionLetGoOfMeanwhile_attachesNothing_andIsAnsweredAsOneWithNoSession() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var appId = security.newSessionId();
        var creation = new HashMap<String, Object>();
        creation.put(RemoteDataSecurity.CHANNEL_KEY, new byte[32]);
        var app = registry.getOrCreate(appId, creation);
        var first = new HostConformanceTest.FakeConnection();
        app.getRemote()
                .attach(first, new byte[32]);
        // the release comes after the dispatcher found the session alive, before the handshake attaches it
        app.release();

        var handshake = new HashMap<String, Object>();
        handshake.put("requestId", -1.0);
        handshake.put("protocol", 2.0);
        var later = new HostConformanceTest.FakeConnection();
        var answer = app.getRemote()
                .acceptHandshake(later, new byte[32], "server-key", handshake);

        assertEquals("no answer of a session that is gone", null, answer);
        assertTrue("the socket is not attached", app.getRemote()
                .getWsSession() != later);
        assertEquals(List.of(), later.sent);
    }

    @Test
    public void theFirstWakeUp_isNeverTakenForOneTooClose() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var creation = new HashMap<String, Object>();
        creation.put(RemoteDataSecurity.CHANNEL_KEY, new byte[32]);
        var app = registry.getOrCreate(security.newSessionId(), creation);
        try {
            assertTrue("a gap back from now", System.nanoTime() - app.getLastWakeupNanos() >= 16_000_000L);
        } finally {
            app.release();
        }
    }

    @Test
    public void aSessionWhoseSocketClosedWithNoNotice_isIdle() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var appId = security.newSessionId();
        var creation = new HashMap<String, Object>();
        creation.put(RemoteDataSecurity.CHANNEL_KEY, new byte[32]);
        var app = registry.getOrCreate(appId, creation);
        try {
            var open = new boolean[] { true };
            var connection = new HostConformanceTest.FakeConnection() {
                @Override
                public boolean isOpen() {
                    return open[0];
                }
            };
            app.getRemote()
                    .attach(connection, new byte[32]);
            assertTrue("an open socket holds it", !app.getRemote()
                    .claimIfIdle());

            open[0] = false;
            assertTrue("a closed one does not", app.getRemote()
                    .claimIfIdle());
        } finally {
            app.release();
        }
    }
}
