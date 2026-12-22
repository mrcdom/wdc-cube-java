package br.com.wdc.framework.cube.remote.javalin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.com.wdc.framework.commons.security.ChannelCrypto;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.conformance.ConformanceApplication;
import br.com.wdc.framework.cube.remote.conformance.FixtureMatcher;
import io.javalin.Javalin;

/**
 * The host fixtures of {@code conformance/host/} over the WebSocket route: the same messages as the in-process runner,
 * through Javalin, with the close codes the socket gets. A step after the host closed the socket goes on a new one, as
 * a client that connects again.
 */
@RunWith(Parameterized.class)
public class DispatcherControllerTest {

    private static final Path FIXTURES = Path.of("../conformance/host");
    private static final Duration WAIT = Duration.ofSeconds(5);
    private static final Duration QUIET = Duration.ofMillis(300);

    private static final Defer CLEAN_UP = new Defer();
    private static Javalin javalin;

    @Parameters(name = "{0}")
    public static List<Object[]> fixtures() throws IOException {
        try (Stream<Path> files = Files.list(FIXTURES)) {
            var found = files.filter(f -> f.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .map(f -> new Object[] { f.getFileName().toString(), f })
                    .toList();
            assertFalse("no host fixtures in " + FIXTURES.toAbsolutePath(), found.isEmpty());
            return found;
        }
    }

    private final Path file;

    public DispatcherControllerTest(String name, Path file) {
        this.file = file;
    }

    @BeforeClass
    public static void startHost() {
        var security = RemoteAppSecurity.withKey(new byte[32]);
        var registry = ConformanceApplication.registry(security);
        var module = new RemoteHostModule<>(security, registry);
        module.start(CLEAN_UP);
        javalin = Javalin.create(module::configure)
                .start("127.0.0.1", 0);
    }

    @AfterClass
    public static void stopHost() {
        if (javalin != null) {
            javalin.stop();
        }
        CLEAN_UP.run();
    }

    @Test
    public void run() throws Exception {
        var fixture = JsonParser.parseString(Files.readString(this.file)).getAsJsonObject();
        var base = "http://127.0.0.1:" + javalin.port();
        var http = HttpClient.newHttpClient();
        var init = http.send(HttpRequest.newBuilder(URI.create(base + "/api/session/init")).build(),
                HttpResponse.BodyHandlers.ofString());
        var appId = JsonParser.parseString(init.body()).getAsJsonObject().get("appId").getAsString();
        var socketUri = URI.create(base.replaceFirst("^http", "ws") + "/dispatcher/" + appId);

        var matcher = new FixtureMatcher();
        Listener listener = null;
        WebSocket ws = null;
        var steps = fixture.getAsJsonArray("steps");
        try {
            for (int i = 0; i < steps.size(); i++) {
                var step = steps.get(i).getAsJsonObject();
                if (ws == null || listener.closed.isDone()) {
                    listener = new Listener();
                    ws = http.newWebSocketBuilder().buildAsync(socketUri, listener).join();
                }
                var message = withClientKey(matcher.substitute(step.get("send")));
                ws.sendText(message.toString(), true).join();
                try {
                    var refused = false;
                    if (step.has("expect")) {
                        var text = listener.messages.poll(WAIT.toMillis(), TimeUnit.MILLISECONDS);
                        assertNotNull("no answer", text);
                        matcher.match(step.get("expect"), JsonParser.parseString(text), "$");
                        refused = parse(text).has("error");
                    } else if (step.has("expectNothing")) {
                        assertNull("unexpected message",
                                listener.messages.poll(QUIET.toMillis(), TimeUnit.MILLISECONDS));
                    }
                    if (step.has("expectClosed")) {
                        assertEquals(step.get("expectClosed").getAsInt(),
                                listener.closed.get(WAIT.toMillis(), TimeUnit.MILLISECONDS).intValue());
                    } else if (refused) {
                        // a refusal closes the socket: the next step connects again
                        listener.closed.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
                    }
                } catch (AssertionError e) {
                    throw new AssertionError("step " + (i + 1) + ": " + e.getMessage(), e);
                }
            }
        } finally {
            if (ws != null) {
                ws.abort();
            }
        }
    }

    /** {@code "$clientKey"}: the public key of a new P-256 key pair. */
    private static JsonElement withClientKey(JsonElement message) {
        var obj = message.getAsJsonObject();
        if (obj.has("clientKey") && "$clientKey".equals(obj.get("clientKey").getAsString())) {
            obj.addProperty("clientKey", ChannelCrypto.encodePublicKey(ChannelCrypto.newKeyPair().getPublic()));
        }
        return obj;
    }

    static JsonObject parse(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static final class Listener implements WebSocket.Listener {

        final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private final List<CharSequence> parts = new ArrayList<>();

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            this.parts.add(data);
            if (last) {
                this.messages.add(String.join("", this.parts));
                this.parts.clear();
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            this.closed.complete(statusCode);
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            this.closed.completeExceptionally(error);
        }
    }
}
