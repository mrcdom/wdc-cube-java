package br.com.wdc.framework.cube.remote.conformance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Base64;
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
    private static final class FakeConnection implements WebSocketConnection {

        final String id = UUID.randomUUID().toString();
        final List<String> sent = new ArrayList<>();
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
        var dispatcher = new RemoteDispatcher(registry, security);
        var appId = security.newSessionId();
        var connection = new FakeConnection();
        dispatcher.connected(appId, connection);

        var matcher = new FixtureMatcher();
        var steps = fixture.getAsJsonArray("steps");
        try {
            for (int i = 0; i < steps.size(); i++) {
                var step = steps.get(i).getAsJsonObject();
                int sentBefore = connection.sent.size();
                int closesBefore = connection.closes.size();
                var message = withClientKey(matcher.substitute(step.get("send")));
                dispatcher.received(appId, connection, message.toString());
                var answers = connection.sent.subList(sentBefore, connection.sent.size());
                try {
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

    /** {@code "$clientKey"}: a new P-256 public key, as a client makes one for its handshake. */
    private static JsonElement withClientKey(JsonElement message) {
        var obj = message.getAsJsonObject();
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
