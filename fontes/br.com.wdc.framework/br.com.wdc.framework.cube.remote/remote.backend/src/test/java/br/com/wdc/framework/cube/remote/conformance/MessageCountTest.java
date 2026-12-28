package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;

/**
 * The host tells of every client message it handles: the handshake, and one it refuses, too. One not carried out (one
 * it cannot read, a handshake refused for its version or its key) counts as failed.
 */
public class MessageCountTest {

    @Test
    public void theHandshake_andAMessageRefused_areCounted() throws Exception {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        List<Boolean> handled = Collections.synchronizedList(new ArrayList<>());
        registry.onMessage((nanos, failed) -> handled.add(failed));
        var dispatcher = new RemoteDispatcher(registry);
        var appId = security.newSessionId();

        // a message before any handshake is refused, and counted as failed
        var early = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), early);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), early, "{\"requestId\": 0, \"event\": [], \"storage\": {}}");
        assertEquals(List.of(true), handled);

        var connection = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), connection);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, HostConformanceTest
                .withClientKey(JsonParser.parseString("{\"requestId\": -1, \"clientKey\": \"$clientKey\", \"appId\": \"$appId\", \"protocol\": 3}"), appId)
                .toString());
        dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}");
        try {
            assertEquals("the handshake and the first message, carried out", List.of(true, false, false), handled);
        } finally {
            registry.get(appId)
                    .release();
        }
    }

    @Test
    public void aMessageThatIsNotCarriedOut_countsAsFailed_andTheRefusalSaysItsFieldsInOrder() throws Exception {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        List<Boolean> handled = Collections.synchronizedList(new ArrayList<>());
        registry.onMessage((nanos, failed) -> handled.add(failed));
        var dispatcher = new RemoteDispatcher(registry);
        var appId = security.newSessionId();

        var unreadable = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), unreadable);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), unreadable, "not json");
        assertEquals("unreadable", List.of(true), handled);

        var oldVersion = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), oldVersion);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), oldVersion, "{\"requestId\": -1, \"clientKey\": \"x\", \"appId\": \"" + appId + "\", \"protocol\": 99}");
        assertEquals("a version it does not speak", List.of(true, true), handled);
        assertEquals(List.of("requestId", "error", "protocols"), List.copyOf(JsonParser
                .parseString(oldVersion.sent.get(0))
                .getAsJsonObject()
                .keySet()));

        var badKey = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), badKey);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), badKey, "{\"requestId\": -1, \"clientKey\": \"not a key\", \"appId\": \"" + appId + "\", \"protocol\": 3}");
        assertEquals("a key it cannot use", List.of(true, true, true), handled);

        var accepted = new HostConformanceTest.FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), accepted);
        dispatcher.received(RemoteAppSecurity.routeOf(appId), accepted, HostConformanceTest
                .withClientKey(JsonParser.parseString("{\"requestId\": -1, \"clientKey\": \"$clientKey\", \"appId\": \"$appId\", \"protocol\": 3}"), appId)
                .toString());
        assertEquals("a handshake accepted", List.of(true, true, true, false), handled);
        assertEquals(List.of("requestId", "serverKey", "protocol"), List.copyOf(JsonParser
                .parseString(accepted.sent.get(0))
                .getAsJsonObject()
                .keySet()));
    }
}
