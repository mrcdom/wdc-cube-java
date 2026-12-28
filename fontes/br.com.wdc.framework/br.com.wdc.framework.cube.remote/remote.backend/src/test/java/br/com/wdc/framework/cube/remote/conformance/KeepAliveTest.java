package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;

/** The keep-alive, the browser view's event 2, is no step of the user's: it does not wait for a slow action. */
public class KeepAliveTest {

    @Test
    public void theKeepAlive_isAnswered_whileASlowActionRuns() throws Exception {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var dispatcher = new RemoteDispatcher(registry);
        var appId = security.newSessionId();
        var connection = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), connection);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, HostConformanceTest
                .withClientKey(JsonParser.parseString("{\"requestId\": -1, \"clientKey\": \"$clientKey\", \"appId\": \"$appId\", \"protocol\": 3}"), appId)
                .toString());
        dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}");
        var app = registry.get(appId);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var action = Thread.ofVirtual()
                .start(() -> app.runAction(() -> {
                    started.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread()
                                .interrupt();
                    }
                }));
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            int before = connection.sent.size();

            var keepAlive = Thread.ofVirtual()
                    .start(() -> dispatcher.received(RemoteAppSecurity.routeOf(appId), connection,
                            "{\"requestId\": 1, \"event\": [\"7b32e816a191:0:2\"]}"));
            keepAlive.join(5_000);

            assertEquals("answered while the action still runs", before + 1, connection.sent.size());
            assertTrue(connection.sent.get(before), connection.sent.get(before)
                    .contains("\"requestId\":1"));
        } finally {
            release.countDown();
            action.join(5_000);
            app.release();
        }
    }
}
