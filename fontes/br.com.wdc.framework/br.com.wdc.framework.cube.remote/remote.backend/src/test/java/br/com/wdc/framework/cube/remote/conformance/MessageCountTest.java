package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;

/** The host tells of every client message it handles: the handshake, and one it refuses, too. */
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
        dispatcher.connected(appId, early);
        dispatcher.received(appId, early, "{\"requestId\": 0, \"event\": [], \"storage\": {}}");
        assertEquals(List.of(true), handled);

        var connection = new HostConformanceTest.FakeConnection();
        dispatcher.connected(appId, connection);
        dispatcher.received(appId, connection, HostConformanceTest
                .withClientKey(JsonParser.parseString("{\"requestId\": -1, \"clientKey\": \"$clientKey\", \"protocol\": 2}"))
                .toString());
        dispatcher.received(appId, connection, "{\"requestId\": 0, \"event\": [\"7b32e816a191:0:2\"], \"storage\": {}}");
        try {
            assertEquals("the handshake and the first message, carried out", List.of(true, false, false), handled);
        } finally {
            registry.get(appId)
                    .release();
        }
    }
}
