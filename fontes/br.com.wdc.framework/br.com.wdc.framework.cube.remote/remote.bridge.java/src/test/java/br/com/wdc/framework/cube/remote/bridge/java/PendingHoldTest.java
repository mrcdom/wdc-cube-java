package br.com.wdc.framework.cube.remote.bridge.java;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.security.ChannelCrypto;
import io.javalin.Javalin;
import io.javalin.websocket.WsContext;

/**
 * A navigation held while its loads are pending is let go of {@link HostClientSession#HOLD_LIMIT} after
 * it arrived when nothing says the loads are answered: an answer awaited by its request id still comes.
 */
public class PendingHoldTest {

    private static final String APP_ID = "hold.session";

    private Javalin host;
    private final LinkedBlockingQueue<String> sent = new LinkedBlockingQueue<>();
    private final CompletableFuture<WsContext> connection = new CompletableFuture<>();
    private HostClient client;

    @Before
    public void startHost() {
        host = Javalin.create(config -> {
            config.routes.get("/api/session/init", ctx -> ctx.contentType("application/json").result("{\"appId\":\"" + APP_ID + "\"}"));
            config.routes.ws("/dispatcher/{id}", ws -> {
                ws.onConnect(connection::complete);
                ws.onMessage(ctx -> sent.add(ctx.message()));
            });
        }).start("127.0.0.1", 0);
    }

    @After
    public void stopHost() {
        if (client != null) {
            client.close();
        }
        host.stop();
    }

    @Test
    public void aHeldAnswerComesAfterTheHoldLimit() throws Exception {
        client = HostClient.open(new HostClient.Options("http://127.0.0.1:" + host.port()));
        var ws = connection.get(5, TimeUnit.SECONDS);
        var hello = JsonParser.parseString(sent.poll(5, TimeUnit.SECONDS))
                .getAsJsonObject();
        assertTrue(hello.has("clientKey"));
        var pair = ChannelCrypto.newKeyPair();
        ws.send("{\"requestId\":-1,\"ping\":true,\"protocol\":2,\"serverKey\":\""
                + ChannelCrypto.encodePublicKey(pair.getPublic()) + "\"}");
        var start = JsonParser.parseString(sent.poll(5, TimeUnit.SECONDS))
                .getAsJsonObject();
        assertEquals(client.startRequestId(), start.get("requestId")
                .getAsLong());
        ws.send("{\"requestId\":" + client.startRequestId() + ",\"uri\":\"start\"}");
        client.awaitResponseFor(client.startRequestId(), Duration.ofSeconds(5));

        long requestId = client.submit("c8a1f0e2b7d4:5", 3, Map.of());
        long before = System.nanoTime();
        ws.send("{\"requestId\":" + requestId + ",\"uri\":\"home\",\"pending\":true,"
                + "\"scopes\":[{\"#\":\"c8a1f0e2b7d4:5\",\"name\":\"Product A\"}]}");

        var answer = client.awaitResponseFor(requestId, Duration.ofSeconds(5));
        long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before);

        assertEquals("home", answer.uri());
        assertEquals("Product A", client.scope("c8a1f0e2b7d4:5")
                .getString("name"));
        assertTrue("held for " + waited + " ms", waited >= HostClientSession.HOLD_LIMIT.toMillis() - 50);
    }
}
