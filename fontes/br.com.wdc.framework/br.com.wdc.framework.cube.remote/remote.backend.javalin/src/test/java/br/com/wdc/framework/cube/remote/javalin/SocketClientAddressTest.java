package br.com.wdc.framework.cube.remote.javalin;

import static org.junit.Assert.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import br.com.wdc.framework.commons.net.TrustedProxies;
import io.javalin.Javalin;

/**
 * A socket's client is the one {@code X-Real-IP} names only when the socket comes from a trusted proxy; from anyone
 * else, the header is whatever the client sent, and the socket's own address is the client's.
 */
public class SocketClientAddressTest {

    private static Javalin javalin;

    @BeforeClass
    public static void start() {
        javalin = Javalin.create(config -> {
            config.routes.ws("/none", ws -> ws.onConnect(ctx -> ctx.send(String.valueOf(
                    new JavalinWebSocketConnection(ctx, TrustedProxies.NONE).clientIp()))));
            config.routes.ws("/trusted", ws -> ws.onConnect(ctx -> ctx.send(String.valueOf(
                    new JavalinWebSocketConnection(ctx, new TrustedProxies(List.of("127.0.0.1"))).clientIp()))));
            config.routes.ws("/other", ws -> ws.onConnect(ctx -> ctx.send(String.valueOf(
                    new JavalinWebSocketConnection(ctx, new TrustedProxies(List.of("10.0.0.0/8"))).clientIp()))));
        }).start("127.0.0.1", 0);
    }

    @AfterClass
    public static void stop() {
        if (javalin != null) {
            javalin.stop();
        }
    }

    private static String clientIpAt(String path, String realIp) throws Exception {
        var answer = new CompletableFuture<String>();
        var builder = HttpClient.newHttpClient()
                .newWebSocketBuilder();
        if (realIp != null) {
            builder.header("X-Real-IP", realIp);
        }
        var ws = builder.buildAsync(URI.create("ws://127.0.0.1:" + javalin.port() + path), new WebSocket.Listener() {
            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                answer.complete(data.toString());
                return null;
            }
        }).get(5, TimeUnit.SECONDS);
        try {
            return answer.get(5, TimeUnit.SECONDS);
        } finally {
            ws.abort();
        }
    }

    @Test
    public void withNoProxy_theHeaderIsNotBelieved() throws Exception {
        assertEquals("127.0.0.1", clientIpAt("/none", "198.51.100.7"));
    }

    @Test
    public void fromATrustedProxy_theHeaderNamesTheClient() throws Exception {
        assertEquals("198.51.100.7", clientIpAt("/trusted", "198.51.100.7"));
        assertEquals("without brackets", "2001:db8::7", clientIpAt("/trusted", "[2001:db8::7]"));
        assertEquals("with no header, the socket's", "127.0.0.1", clientIpAt("/trusted", null));
    }

    @Test
    public void fromAnyoneElse_theHeaderIsNotBelieved() throws Exception {
        assertEquals("127.0.0.1", clientIpAt("/other", "198.51.100.7"));
    }
}
