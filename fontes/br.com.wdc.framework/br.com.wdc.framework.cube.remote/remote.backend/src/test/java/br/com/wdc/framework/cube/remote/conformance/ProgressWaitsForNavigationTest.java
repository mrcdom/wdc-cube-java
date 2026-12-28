package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;

/**
 * What a navigation changes before it is accepted is a screen half built, or one its failure will undo: the flush, which
 * shows an action's progress, waits for it to end, and a navigation that failed shows nothing.
 */
public class ProgressWaitsForNavigationTest {

    private RemoteApplicationRegistry<ConformanceApplication> registry;
    private HostConformanceTest.FakeConnection connection;
    private ConformanceApplication app;

    @Before
    public void startSession() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        this.registry = ConformanceApplication.registry(security);
        var dispatcher = new RemoteDispatcher(this.registry);
        var appId = security.newSessionId();
        this.connection = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), this.connection);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), this.connection, HostConformanceTest
                .withClientKey(JsonParser.parseString("{\"requestId\": -1, \"clientKey\": \"$clientKey\", \"appId\": \"$appId\", \"protocol\": 3}"), appId)
                .toString());
        dispatcher.received(RemoteAppSecurity.routeOf(appId), this.connection, "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}");
        this.app = this.registry.get(appId);
        assertEquals("the handshake's answer and the start's", 2, this.connection.sent.size());
    }

    @After
    public void releaseSession() {
        ConformanceApplication.CounterPresenter.duringApply = scope -> {
            // NOOP
        };
        if (this.app != null) {
            this.app.release();
        }
    }

    @Test
    public void aSlowNavigation_sendsNoScope_untilItIsAccepted() throws Exception {
        var changed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        ConformanceApplication.CounterPresenter.duringApply = scope -> {
            scope.count.set(41);
            changed.countDown();
            await(release);
        };

        var navigation = Thread.ofVirtual()
                .start(() -> this.app.flip("counter?step=1"));
        assertTrue(changed.await(5, TimeUnit.SECONDS));

        assertFalse("busy: the registry tries it again later", this.app.flushDirtyViews());
        assertEquals("nothing of the navigation halfway", 2, this.connection.sent.size());

        release.countDown();
        navigation.join(5_000);
        this.app.flushDirtyViews();

        assertEquals(3, this.connection.sent.size());
        var message = this.connection.sent.get(2);
        assertTrue(message, message.contains("\"count\":41"));
        assertTrue("with the address of the navigation accepted", message.contains("\"uri\""));
    }

    @Test
    public void aNavigationThatFailed_showsNothing() throws Exception {
        var changed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        ConformanceApplication.CounterPresenter.duringApply = scope -> {
            scope.count.set(41);
            changed.countDown();
            await(release);
            throw new IllegalStateException("the navigation fails");
        };

        var navigation = Thread.ofVirtual()
                .start(() -> {
                    try {
                        this.app.flip("counter?step=1");
                    } catch (IllegalStateException expected) {
                        // the failure the test asked for
                    }
                });
        assertTrue(changed.await(5, TimeUnit.SECONDS));
        assertFalse(this.app.flushDirtyViews());

        release.countDown();
        navigation.join(5_000);
        this.app.flushDirtyViews();

        for (var message : this.connection.sent.subList(2, this.connection.sent.size())) {
            assertFalse("the count the failure undid never goes out: " + message, message.contains("\"count\":41"));
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread()
                    .interrupt();
            throw new IllegalStateException(e);
        }
    }
}
