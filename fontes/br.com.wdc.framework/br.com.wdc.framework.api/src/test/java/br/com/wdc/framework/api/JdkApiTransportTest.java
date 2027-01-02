package br.com.wdc.framework.api;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** The JVM's transport against a server that answers by hand: an answer, one that stalls, a caller interrupted. */
public class JdkApiTransportTest {

    /** Ten bytes promised, four sent. */
    private static final String HALF = "HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nhalf";

    private ServerSocket server;
    private URI base;

    /** The request's first line, once the answer was sent. */
    private final CompletableFuture<String> asked = new CompletableFuture<>();

    /** Completes when the client closed its connection. */
    private final CompletableFuture<Void> closed = new CompletableFuture<>();

    @Before
    public void open() throws IOException {
        server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        base = URI.create("http://127.0.0.1:" + server.getLocalPort() + "/api");
    }

    @After
    public void close() throws IOException {
        server.close();
    }

    private void answering(String text) {
        Thread.ofVirtual()
                .start(() -> {
                    try (var socket = server.accept()) {
                        var lines = new BufferedReader(new InputStreamReader(socket.getInputStream(),
                                StandardCharsets.UTF_8));
                        var first = lines.readLine();
                        while (!lines.readLine()
                                .isEmpty()) {
                            // the headers
                        }
                        socket.getOutputStream()
                                .write(text.getBytes(StandardCharsets.UTF_8));
                        asked.complete(first);
                        try {
                            while (lines.read() >= 0) {
                                // until the client closes
                            }
                        } catch (IOException reset) {
                            // closed too
                        }
                        closed.complete(null);
                    } catch (IOException failed) {
                        asked.completeExceptionally(failed);
                    }
                });
    }

    @Test
    public void anAnswer_comesWithItsStatusItsHeadersAndItsBody() {
        answering("HTTP/1.1 404 Not Found\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: 2\r\n"
                + "Server-Timing: total;dur=1\r\n\r\n{}");

        var answer = new JdkApiTransport(base).send("GET", "/things?x=1", Map.of("Accept", "application/json"), null);

        assertEquals("GET /api/things?x=1 HTTP/1.1", asked.join());
        assertEquals(404, answer.status());
        assertEquals("application/json", answer.contentType());
        assertEquals("total;dur=1", answer.headers()
                .get("server-timing"));
        assertArrayEquals("{}".getBytes(StandardCharsets.UTF_8), answer.body());
    }

    /** The request's own timeout stops counting when the headers come. */
    @Test(timeout = 20_000)
    public void aBodyThatStalls_isAFailure_andTheConnectionCloses() throws Exception {
        answering(HALF);
        var transport = new JdkApiTransport(base, Duration.ofMillis(300));

        var failed = assertThrows(UncheckedIOException.class, () -> transport.send("GET", "/things", Map.of(), null));

        assertTrue(String.valueOf(failed.getCause()), failed.getCause() instanceof HttpTimeoutException);
        closed.get(5, TimeUnit.SECONDS);
    }

    @Test(timeout = 20_000)
    public void aCallerInterrupted_stopsWaiting_staysInterrupted_andTheConnectionCloses() throws Exception {
        answering(HALF);
        var interrupted = new CompletableFuture<Boolean>();
        var caller = Thread.ofVirtual()
                .start(() -> {
                    try {
                        new JdkApiTransport(base).send("GET", "/things", Map.of(), null);
                        interrupted.complete(false);
                    } catch (UncheckedIOException stopped) {
                        interrupted.complete(Thread.currentThread()
                                .isInterrupted());
                    }
                });
        asked.get(5, TimeUnit.SECONDS);

        caller.interrupt();

        assertTrue(interrupted.get(5, TimeUnit.SECONDS));
        closed.get(5, TimeUnit.SECONDS);
    }
}
