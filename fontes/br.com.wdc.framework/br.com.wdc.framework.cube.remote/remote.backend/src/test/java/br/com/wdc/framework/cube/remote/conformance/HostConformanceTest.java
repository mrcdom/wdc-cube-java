package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;
import br.com.wdc.framework.cube.remote.WebSocketConnection;

/**
 * Runs every host fixture of {@code conformance/host/} against this host — the {@link RemoteDispatcher}, on a
 * connection the test holds — and the {@link ConformanceApplication}.
 */
@RunWith(Parameterized.class)
public class HostConformanceTest {

    private static final Path FIXTURES = Path.of("../conformance/host");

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

    public HostConformanceTest(String name, Path file) {
        this.file = file;
    }

    /** The socket of the session: what the host sends is recorded, and so is how it closed it. */
    static class FakeConnection implements WebSocketConnection {

        final String id = UUID.randomUUID().toString();
        final List<String> sent = Collections.synchronizedList(new ArrayList<>());
        final List<Integer> closes = new ArrayList<>();

        @Override
        public String id() {
            return this.id;
        }

        @Override
        public synchronized void sendText(String text) {
            this.sent.add(text);
        }

        @Override
        public synchronized void close(int code, String reason) {
            this.closes.add(code);
        }
    }

    @Test
    public void run() throws IOException {
        var fixture = JsonParser.parseString(Files.readString(this.file)).getAsJsonObject();
        var security = RemoteAppSecurity.withKey(UUID.randomUUID().toString().getBytes());
        var registry = ConformanceApplication.registry(security);
        var dispatcher = new RemoteDispatcher(registry);
        var appId = security.newSessionId();
        var connection = new FakeConnection();
        dispatcher.connected(RemoteAppSecurity.routeOf(appId), connection);

        var matcher = new FixtureMatcher();
        var steps = fixture.getAsJsonArray("steps");
        try {
            for (int i = 0; i < steps.size(); i++) {
                var step = steps.get(i).getAsJsonObject();
                int sentBefore = connection.sent.size();
                int closesBefore = connection.closes.size();
                JsonObject fetched = null;
                if (step.has("send")) {
                    var message = withClientKey(matcher.substitute(step.get("send")), appId);
                    dispatcher.received(RemoteAppSecurity.routeOf(appId), connection, message.toString());
                } else if (step.has("sendBinary")) {
                    dispatcher.receivedBinary(RemoteAppSecurity.routeOf(appId), connection,
                            frameOf(matcher.substitute(step.get("sendBinary")).getAsJsonObject()));
                } else if (step.has("fetch")) {
                    fetched = fetch(registry.get(appId), matcher.substitute(step.get("fetch")).getAsString());
                }
                var answers = sentSince(connection, sentBefore);
                try {
                    if (step.has("expectPushed")) {
                        // a message the host sends on its own (a load answered): its flush, which the registry's loop
                        // runs on a host, is run here until it comes
                        var deadline = System.currentTimeMillis() + 5000;
                        while (answers.isEmpty() && System.currentTimeMillis() < deadline) {
                            registry.get(appId)
                                    .getRemote()
                                    .flushDirtyViews();
                            answers = sentSince(connection, sentBefore);
                            if (answers.isEmpty()) {
                                sleep(10);
                            }
                        }
                        if (answers.size() != 1) {
                            fail("expected one message pushed, got " + answers.size() + ": " + answers);
                        }
                        matcher.match(step.get("expectPushed"), JsonParser.parseString(answers.get(0)), "$");
                    }
                    if (step.has("expectFetched")) {
                        matcher.match(step.get("expectFetched"), fetched, "$");
                    }
                    if (step.has("expect")) {
                        if (answers.size() != 1) {
                            fail("expected one answer, got " + answers.size() + ": " + answers);
                        }
                        matcher.match(step.get("expect"), JsonParser.parseString(answers.get(0)), "$");
                    } else if (step.has("expectNothing") && !answers.isEmpty()) {
                        fail("expected no answer, got " + answers);
                    }
                    if (step.has("expectClosed")) {
                        assertEquals("the close codes", List.of(step.get("expectClosed").getAsInt()),
                                connection.closes.subList(closesBefore, connection.closes.size()));
                    }
                } catch (AssertionError e) {
                    throw new AssertionError("step " + (i + 1) + ": " + e.getMessage(), e);
                }
            }
        } finally {
            var app = registry.get(appId);
            if (app != null) {
                app.release();
            }
        }
    }

    /**
     * A binary frame of a file's piece: four bytes (big-endian) with the length of the header, the header and the
     * piece ({@code "base64"}, none when absent).
     */
    public static ByteBuffer frameOf(JsonObject binary) {
        var header = binary.get("header")
                .toString()
                .getBytes(StandardCharsets.UTF_8);
        var piece = binary.has("base64") ? Base64.getDecoder()
                .decode(binary.get("base64")
                        .getAsString())
                : new byte[0];
        var frame = ByteBuffer.allocate(4 + header.length + piece.length);
        frame.putInt(header.length)
                .put(header)
                .put(piece)
                .flip();
        return frame;
    }

    /**
     * Fetches a download's address ({@code download/<n>?exp=…&sig=…}) as the host's route does: {@code {"status": 200,
     * "type", "base64"}}, or {@code {"status": 404}} for one the session does not serve.
     */
    static JsonObject fetch(ConformanceApplication app, String url) {
        var out = new JsonObject();
        var query = url.substring(url.indexOf('?') + 1);
        var id = url.substring("download/".length(), url.indexOf('?'));
        String exp = null;
        String sig = null;
        for (var pair : query.split("&")) {
            var eq = pair.indexOf('=');
            var name = pair.substring(0, eq);
            if (name.equals("exp")) {
                exp = pair.substring(eq + 1);
            } else if (name.equals("sig")) {
                sig = pair.substring(eq + 1);
            }
        }
        var download = app == null ? null : app.getRemote()
                .findDownload(id, exp, sig)
                .orElse(null);
        if (download == null) {
            out.addProperty("status", 404);
            return out;
        }
        try {
            out.addProperty("status", 200);
            out.addProperty("type", download.type());
            out.addProperty("base64", Base64.getEncoder()
                    .encodeToString(download.content()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        app.getRemote()
                .downloadFetched(download);
        return out;
    }

    /** What the host sent since the step began, a copy: a load's answer may come from another thread. */
    private static List<String> sentSince(FakeConnection connection, int before) {
        synchronized (connection.sent) {
            return List.copyOf(connection.sent.subList(before, connection.sent.size()));
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * {@code "$clientKey"}: a new P-256 public key, as a client makes one for its handshake; {@code "$appId"}: the
     * session id the socket proves its session with.
     */
    static JsonElement withClientKey(JsonElement message, String appId) {
        var obj = message.getAsJsonObject();
        if (obj.has("appId") && "$appId".equals(obj.get("appId").getAsString())) {
            obj.addProperty("appId", appId);
        }
        if (obj.has("clientKey") && "$clientKey".equals(obj.get("clientKey").getAsString())) {
            try {
                var generator = KeyPairGenerator.getInstance("EC");
                generator.initialize(new ECGenParameterSpec("secp256r1"));
                obj.addProperty("clientKey", Base64.getEncoder()
                        .encodeToString(generator.generateKeyPair().getPublic().getEncoded()));
            } catch (java.security.GeneralSecurityException e) {
                throw new IllegalStateException(e);
            }
        }
        return obj;
    }

    static JsonObject parse(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }
}
