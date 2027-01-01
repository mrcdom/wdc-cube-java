package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.CapacityExceededException;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;
import br.com.wdc.framework.cube.remote.RemoteProtocol;

/**
 * What one socket, or one client, may hold: a socket that sends no handshake in time is closed and holds nothing, and
 * a client address holds at most its share of the sessions.
 */
public class SocketLimitsTest {

    /** A socket whose client is at {@code ip}. */
    static final class ConnectionAt extends HostConformanceTest.FakeConnection {

        private final String ip;

        ConnectionAt(String ip) {
            this.ip = ip;
        }

        @Override
        public String clientIp() {
            return this.ip;
        }
    }

    /** Keeps what it is asked to run later, for the test to run it. */
    static final class HeldWork implements ScheduledExecutor {

        final List<ThrowingRunnable> later = new ArrayList<>();

        @Override
        public Registration execute(ThrowingRunnable command) {
            return Registration.noop();
        }

        @Override
        public Registration schedule(ThrowingRunnable command, Duration delay) {
            this.later.add(command);
            return () -> this.later.remove(command);
        }

        @Override
        public Registration scheduleAtFixedRate(ThrowingRunnable command, Duration initialDelay, Duration period) {
            return Registration.noop();
        }

        @Override
        public Registration scheduleWithFixedDelay(ThrowingRunnable command, Duration initialDelay, Duration delay) {
            return Registration.noop();
        }

        void runAll() throws Throwable {
            for (var command : List.copyOf(this.later)) {
                command.run();
            }
        }
    }

    private static String handshake(String appId) {
        return HostConformanceTest
                .withClientKey(JsonParser.parseString(
                        "{\"requestId\": -1, \"clientKey\": \"$clientKey\", \"appId\": \"$appId\", \"protocol\": 3}"),
                        appId)
                .toString();
    }

    private static final String FIRST = "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}";

    @Test
    public void aSocketWithoutItsHandshakeInTime_isClosed_andOneWithIt_staysOpen() throws Throwable {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var work = new HeldWork();
        var cleanUp = new Defer();
        registry.init(work, cleanUp);
        try {
            var dispatcher = new RemoteDispatcher(registry);
            var silent = new HostConformanceTest.FakeConnection();
            var appId = security.newSessionId();
            dispatcher.connected(RemoteAppSecurity.routeOf(appId), silent);

            var talking = new HostConformanceTest.FakeConnection();
            var otherId = security.newSessionId();
            dispatcher.connected(RemoteAppSecurity.routeOf(otherId), talking);
            dispatcher.received(RemoteAppSecurity.routeOf(otherId), talking, handshake(otherId));
            assertEquals("its handshake took the close away", 1, work.later.size());

            work.runAll();

            assertEquals(List.of(RemoteProtocol.CLOSE_POLICY_VIOLATION), silent.closes);
            assertEquals(List.of(), talking.closes);
            // the closed socket holds nothing: a late handshake on it is not read
            dispatcher.received(RemoteAppSecurity.routeOf(appId), silent, handshake(appId));
            assertEquals(List.of(), silent.sent);
        } finally {
            cleanUp.run();
        }
    }

    @Test
    public void anAddressPastItsShare_isRefused_andAnotherGoesOn() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        RemoteApplicationRegistry<ConformanceApplication> registry = ConformanceApplication.registry(security);
        registry.setSessionsPerAddress(1);
        var dispatcher = new RemoteDispatcher(registry);
        var made = new ArrayList<String>();
        try {
            var first = security.newSessionId();
            var a = new ConnectionAt("10.0.0.1");
            dispatcher.connected(RemoteAppSecurity.routeOf(first), a);
            dispatcher.received(RemoteAppSecurity.routeOf(first), a, handshake(first));
            dispatcher.received(RemoteAppSecurity.routeOf(first), a, FIRST);
            assertNotNull(registry.get(first));
            made.add(first);

            var second = security.newSessionId();
            var b = new ConnectionAt("10.0.0.1");
            dispatcher.connected(RemoteAppSecurity.routeOf(second), b);
            dispatcher.received(RemoteAppSecurity.routeOf(second), b, handshake(second));
            dispatcher.received(RemoteAppSecurity.routeOf(second), b, FIRST);
            assertNull("its address holds its share", registry.get(second));
            assertEquals(List.of(RemoteProtocol.CLOSE_CAPACITY_EXCEEDED), b.closes);

            var third = security.newSessionId();
            var c = new ConnectionAt("10.0.0.2");
            dispatcher.connected(RemoteAppSecurity.routeOf(third), c);
            dispatcher.received(RemoteAppSecurity.routeOf(third), c, handshake(third));
            dispatcher.received(RemoteAppSecurity.routeOf(third), c, FIRST);
            assertNotNull("another address takes its own", registry.get(third));
            made.add(third);
        } finally {
            for (var id : made) {
                var app = registry.get(id);
                if (app != null) {
                    app.release();
                }
            }
        }
    }

    /**
     * A burst from one address is counted as it comes: each session counts the moment it is made, before any
     * connection of it says where its client is.
     */
    @Test
    public void aBurstFromOneAddress_getsOnlyItsShare() throws Exception {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        RemoteApplicationRegistry<ConformanceApplication> registry = ConformanceApplication.registry(security);
        registry.setSessionsPerAddress(3);
        var ids = new ArrayList<String>();
        for (int i = 0; i < 24; i++) {
            ids.add(security.newSessionId());
        }
        var start = new java.util.concurrent.CountDownLatch(1);
        var threads = new ArrayList<Thread>();
        try {
            for (var id : ids) {
                threads.add(Thread.ofVirtual()
                        .start(() -> {
                            try {
                                start.await();
                                registry.getOrCreate(id, new java.util.HashMap<>(), "10.0.0.9");
                            } catch (InterruptedException e) {
                                Thread.currentThread()
                                        .interrupt();
                            } catch (CapacityExceededException refused) {
                                // past its share
                            }
                        }));
            }
            start.countDown();
            for (var thread : threads) {
                thread.join(10_000);
            }
            assertEquals("the address gets its share, no more", 3, ids.stream()
                    .filter(id -> registry.get(id) != null)
                    .count());
        } finally {
            for (var id : ids) {
                var app = registry.get(id);
                if (app != null) {
                    app.release();
                }
            }
        }
    }
}
