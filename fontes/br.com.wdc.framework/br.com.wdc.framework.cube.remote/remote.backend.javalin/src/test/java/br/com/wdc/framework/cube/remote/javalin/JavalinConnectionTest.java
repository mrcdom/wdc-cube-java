package br.com.wdc.framework.cube.remote.javalin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteDataSecurity;
import br.com.wdc.framework.cube.remote.conformance.ConformanceApplication;
import io.javalin.Javalin;

/** A Javalin socket as a session's connection, and the answer of a host at capacity. */
public class JavalinConnectionTest {

    private static final Defer CLEAN_UP = new Defer();
    private static Javalin javalin;
    private static volatile CompletableFuture<JavalinWebSocketConnection> connected;
    private static volatile CountDownLatch closed;

    @BeforeClass
    public static void start() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        registry.setMaxSessions(1);
        var creation = new HashMap<String, Object>();
        creation.put(RemoteDataSecurity.CHANNEL_KEY, new byte[32]);
        var full = registry.getOrCreate(security.newSessionId(), creation);
        CLEAN_UP.push(full::release);
        var sessionInit = new SessionInitController(registry);
        javalin = Javalin.create(config -> {
            sessionInit.configure(config);
            config.routes.ws("/socket", ws -> {
                ws.onConnect(ctx -> connected.complete(new JavalinWebSocketConnection(ctx, TrustedProxies.NONE)));
                ws.onClose(ctx -> closed.countDown());
            });
        }).start("127.0.0.1", 0);
    }

    @AfterClass
    public static void stop() {
        if (javalin != null) {
            javalin.stop();
        }
        CLEAN_UP.run();
    }

    private static WebSocket connect(WebSocket.Listener listener) throws Exception {
        connected = new CompletableFuture<>();
        closed = new CountDownLatch(1);
        return HttpClient.newHttpClient()
                .newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + javalin.port() + "/socket"), listener)
                .get(5, TimeUnit.SECONDS);
    }

    @Test
    public void aClosedSocket_sendsNothing_andSaysSo() throws Exception {
        var client = connect(new WebSocket.Listener() {
        });
        var connection = connected.get(5, TimeUnit.SECONDS);
        assertTrue(connection.isOpen());

        client.sendClose(WebSocket.NORMAL_CLOSURE, "bye")
                .get(5, TimeUnit.SECONDS);
        assertTrue(closed.await(5, TimeUnit.SECONDS));
        // the socket is closed once the server's close handler returned
        for (int i = 0; i < 100 && connection.isOpen(); i++) {
            Thread.sleep(20);
        }

        assertFalse(connection.isOpen());
        var refused = assertThrows(UncheckedIOException.class, () -> connection.sendText("late"));
        assertTrue(refused.getCause() instanceof IOException);
    }

    @Test
    public void twoThreadsWriting_sendTwoWholeMessages() throws Exception {
        var received = new CopyOnWriteArrayList<String>();
        var both = new CountDownLatch(2);
        var client = connect(new WebSocket.Listener() {
            private final StringBuilder message = new StringBuilder();

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                this.message.append(data);
                if (last) {
                    received.add(this.message.toString());
                    this.message.setLength(0);
                    both.countDown();
                }
                webSocket.request(1);
                return null;
            }
        });
        try {
            var connection = connected.get(5, TimeUnit.SECONDS);
            var a = "a".repeat(200_000);
            var b = "b".repeat(200_000);

            var first = Thread.ofVirtual()
                    .start(() -> connection.sendText(a));
            var second = Thread.ofVirtual()
                    .start(() -> connection.sendText(b));
            first.join(5_000);
            second.join(5_000);

            assertTrue(both.await(10, TimeUnit.SECONDS));
            assertEquals(2, received.size());
            assertTrue("each message whole", List.of(a, b)
                    .containsAll(received));
        } finally {
            client.abort();
        }
    }

    @Test
    public void aHostAtCapacity_answersInJson() throws Exception {
        var answer = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + javalin.port() + "/api/session/init"))
                        .build(), HttpResponse.BodyHandlers.ofString());

        assertEquals(503, answer.statusCode());
        assertTrue(answer.headers()
                .firstValue("Content-Type")
                .orElse("")
                .startsWith("application/json"));
        assertEquals("{\"error\":\"capacity_exceeded\"}", answer.body());
    }
}
