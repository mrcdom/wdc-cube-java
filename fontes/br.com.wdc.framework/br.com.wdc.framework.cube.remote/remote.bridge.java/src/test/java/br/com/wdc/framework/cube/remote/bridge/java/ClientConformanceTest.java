package br.com.wdc.framework.cube.remote.bridge.java;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.security.ChannelCrypto;
import br.com.wdc.framework.commons.storage.ClientStorage;

/**
 * The client fixtures of the remote protocol ({@code conformance/client/*.json}), run against {@link HostClient} with
 * a fake socket ({@link Transport}): the runner plays the host, the client is the one under test. The runner hands
 * each message the fixture receives to the client's socket and reads what the client sends on it; the session id
 * comes from a stand-in for {@code /api/session/init}, another at each call, and a reload is recorded, not done.
 */
@RunWith(Parameterized.class)
public class ClientConformanceTest {

    /** The fixtures; {@code -Dconformance.client=<folder>} runs another copy of them. */
    private static final Path FIXTURES = Path.of(System.getProperty("conformance.client", "../conformance/client"));
    private static final Duration WAIT = Duration.ofSeconds(5);
    private static final Duration QUIET = Duration.ofMillis(500);
    private static final String KEEP_ALIVE = HostClient.BROWSER_VSID + ":2";
    private static final Gson GSON = new GsonBuilder().serializeNulls()
            .create();

    /**
     * The fixtures of the browser's history (its entries, {@code replaceState}, {@code pushState}, a Back of the
     * user's): a Java client has no browser history to check them against. Its address is the last {@code uri} the
     * host sent, and {@link HostClient#navigate} moves it as a Back does.
     */
    private static final Set<String> NO_BROWSER_HISTORY = Set.of("14-history.json", "15-back-across-a-drop.json",
            "19-progress-address.json", "20-progress-address-across-a-drop-and-two-steps.json",
            "26-history-replace.json", "28-history-replace-up-to.json", "33-an-address-while-stepping-back.json");

    /**
     * The fixtures of a view on screen when the host releases it: a Java client has no screen of its own, and drops a
     * released scope at once. What is on screen is its technology's, which lets go of a released view itself.
     */
    private static final Set<String> NO_SCREEN = Set.of("22-a-released-view-on-screen.json");

    @Parameters(name = "{0}")
    public static Collection<Object[]> fixtures() throws IOException {
        try (Stream<Path> files = Files.list(FIXTURES)) {
            return files.filter(p -> p.toString()
                    .endsWith(".json"))
                    .sorted()
                    .map(p -> new Object[] { p.getFileName()
                            .toString(), p })
                    .toList();
        }
    }

    private final String name;
    private final Path fixture;

    private final FakeTransport transport = new FakeTransport();
    private final AtomicInteger sessionIds = new AtomicInteger();
    private final Map<String, JsonElement> captures = new HashMap<>();
    /** The tab's storage, which a reload keeps, and the site's. */
    private final MapClientStorage tab = new MapClientStorage();
    private final MapClientStorage site = new MapClientStorage();
    private HostClient client;
    /** The sockets the client opened up to the one the steps are about. */
    private int socketsSeen;
    private volatile boolean reloaded;
    /** The page's language and time zone, as the fixture gives them; none unless it does. */
    private volatile ClientLocale locale = ClientLocale.UNKNOWN;
    /** Opens once the fixture releases the files it chose held. */
    private final CountDownLatch filesReleased = new CountDownLatch(1);

    public ClientConformanceTest(String name, Path fixture) {
        this.name = name;
        this.fixture = fixture;
    }

    @After
    public void stop() {
        if (client != null) {
            client.close();
        }
        transport.events.shutdownNow();
    }

    @Test
    public void run() throws Exception {
        Assume.assumeFalse(name + ": a Java client has no browser history", NO_BROWSER_HISTORY.contains(name));
        Assume.assumeFalse(name + ": a Java client has no screen of its own", NO_SCREEN.contains(name));
        var steps = JsonParser.parseString(Files.readString(fixture))
                .getAsJsonObject()
                .getAsJsonArray("steps");
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i)
                    .getAsJsonObject();
            try {
                run(step);
            } catch (AssertionError | RuntimeException failed) {
                throw new AssertionError("step " + (i + 1) + " " + step + ": " + failed.getMessage(), failed);
            }
        }
    }

    private void run(JsonObject step) throws Exception {
        if (step.has("start")) {
            start(step.getAsJsonObject("start"));
        } else if (step.has("expectSent")) {
            var message = nextSent(WAIT);
            assertNotNull("the client sent nothing", message);
            match(step.get("expectSent"), storagePlain(message), "$");
        } else if (step.has("expectNothingSent")) {
            var message = nextSent(QUIET);
            if (message != null) {
                fail("expected nothing sent, got " + message);
            }
        } else if (step.has("receive")) {
            var message = storageCiphered(withServerKey(substitute(step.get("receive")).getAsJsonObject()));
            transport.current()
                    .receive(GSON.toJson(message));
        } else if (step.has("setField")) {
            var field = step.getAsJsonObject("setField");
            client.setFormField(text(field.get("vsid")), field.get("name")
                    .getAsString(), GSON.fromJson(field.get("value"), Object.class));
        } else if (step.has("chooseFiles")) {
            // the user chooses files: the client keeps them and the event's form data tells the host what they are
            var choose = step.getAsJsonObject("chooseFiles");
            var files = new ArrayList<ClientFiles.Kept>();
            for (var file : choose.getAsJsonArray("files")) {
                var given = file.getAsJsonObject();
                var bytes = Base64.getDecoder()
                        .decode(given.get("base64")
                                .getAsString());
                // a held file is read only once the fixture releases the files (releaseFiles)
                boolean held = given.has("held") && given.get("held")
                        .getAsBoolean();
                files.add(new ClientFiles.Kept(given.get("name")
                        .getAsString(), given.has("type") ? given.get("type")
                                .getAsString() : "",
                        bytes.length, () -> {
                            if (held) {
                                awaitRelease();
                            }
                            return new ByteArrayInputStream(bytes);
                        }));
            }
            var chosen = client.chooseFiles(files);
            if (choose.has("expectChosen")) {
                match(choose.get("expectChosen"), GSON.toJsonTree(chosen), "$.chosen");
            }
            client.setFormField(text(choose.get("vsid")), choose.get("name")
                    .getAsString(), chosen);
        } else if (step.has("releaseFiles")) {
            filesReleased.countDown();
        } else if (step.has("fire")) {
            var fire = step.getAsJsonObject("fire");
            client.submit(text(fire.get("vsid")), fire.get("event")
                    .getAsInt(), null);
        } else if (step.has("expectScope")) {
            var expected = step.getAsJsonObject("expectScope");
            var vsid = text(expected.get("vsid"));
            var scope = client.scope(vsid);
            assertNotNull("no view " + vsid, scope);
            match(expected.get("scope"), GSON.toJsonTree(scope.values()), "$");
        } else if (step.has("mount") || step.has("unmount")) {
            // a Java client has no screen of its own: what is on screen is its technology's
        } else if (step.has("expectNoView")) {
            var vsid = text(step.get("expectNoView"));
            assertTrue("the view " + vsid + " is still there", client.scope(vsid) == null);
        } else if (step.has("setLocale")) {
            locale = localeOf(step.getAsJsonObject("setLocale"));
        } else if (step.has("closeSocket")) {
            transport.current()
                    .closedByHost(step.get("closeSocket")
                            .getAsInt());
        } else if (step.has("socketError")) {
            transport.current()
                    .failed();
        } else if (step.has("expectNoReconnect")) {
            // longer than the first wait before a reconnection
            assertFalse("the client connected again", transport.awaitSockets(socketsSeen + 1, Duration.ofSeconds(3)));
        } else if (step.has("expectReconnect")) {
            // the socket the steps were about is gone: the client opens another, maybe before this step comes
            assertTrue("the client did not connect again", transport.awaitSockets(socketsSeen + 1, WAIT));
            socketsSeen = transport.sockets.size();
        } else if (step.has("expectKept")) {
            for (var scope : step.getAsJsonObject("expectKept")
                    .entrySet()) {
                match(scope.getValue(), GSON.toJsonTree(storeOf(scope.getKey()).all()), "$." + scope.getKey());
            }
        } else if (step.has("expectReload")) {
            assertEquals("asked for a reload", step.get("expectReload")
                    .getAsBoolean(), reloaded);
        } else if (step.has("expectOutdated")) {
            assertEquals("stopped", step.get("expectOutdated")
                    .getAsBoolean(), client.isOutdated());
        } else {
            fail("unknown step");
        }
    }

    private void awaitRelease() throws IOException {
        try {
            if (!filesReleased.await(WAIT.toSeconds() * 4, TimeUnit.SECONDS)) {
                throw new IOException("the fixture never released the files");
            }
        } catch (InterruptedException e) {
            Thread.currentThread()
                    .interrupt();
            throw new IOException("interrupted while the files were held", e);
        }
    }

    private static ClientLocale localeOf(JsonObject told) {
        var language = told.has("language") ? told.get("language").getAsString() : null;
        var timeZone = told.has("timeZone") ? told.get("timeZone").getAsString() : null;
        return new ClientLocale(language, timeZone);
    }

    /** A new page on the same tab: what the tab keeps stays, and the page before goes away. */
    private void start(JsonObject start) throws InterruptedException {
        if (client != null) {
            client.close();
        }
        reloaded = false;
        locale = start.has("locale") ? localeOf(start.getAsJsonObject("locale")) : ClientLocale.UNKNOWN;
        var kept = start.getAsJsonObject("kept");
        if (kept != null) {
            for (var scope : kept.entrySet()) {
                var store = storeOf(scope.getKey());
                scope.getValue()
                        .getAsJsonObject()
                        .entrySet()
                        .forEach(e -> store.set(e.getKey(), e.getValue()
                                .getAsString()));
            }
        }
        var options = new HostClient.Options("http://conformance.test").withPath(start.get("hash")
                .getAsString())
                .withSessionStorage(tab)
                .withPersistentStorage(site)
                .withOnReload(() -> reloaded = true)
                .withReconnectDelay(Duration.ofMillis(100), Duration.ofSeconds(1))
                .withTransport(transport)
                .withSessionIds(() -> "session-" + sessionIds.incrementAndGet())
                .withLocale(() -> locale);
        // a page without Web Crypto (noWebCrypto) is a browser's case: a Java client always has its cryptography
        if (start.has("keyPairFails") && start.get("keyPairFails")
                .getAsBoolean()) {
            options.withKeyPairs(() -> {
                throw new IllegalStateException("the key pair of the connection cannot be made");
            });
        }
        int before = transport.sockets.size();
        client = HostClient.open(options);
        assertTrue("the client opened no socket", transport.awaitSockets(before + 1, WAIT));
        socketsSeen = transport.sockets.size();
    }

    private ClientStorage storeOf(String scope) {
        return switch (scope) {
            case "session" -> tab;
            case "persistent" -> site;
            case "persistent-secure" -> site.secure();
            default -> throw new AssertionError("no storage scope " + scope);
        };
    }

    // :: What the client sends

    /**
     * The next message the client sent on its socket that is not only a keep-alive (event {@value #KEEP_ALIVE} taken
     * out of each), waiting up to {@code wait}; {@code null} if none.
     */
    private JsonObject nextSent(Duration wait) throws InterruptedException {
        long deadline = System.currentTimeMillis() + wait.toMillis();
        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            var text = remaining > 0 ? transport.current().sent.poll(remaining, TimeUnit.MILLISECONDS) : null;
            if (text == null) {
                return null;
            }
            var message = JsonParser.parseString(text)
                    .getAsJsonObject();
            if (message.has("event")) {
                var events = new JsonArray();
                message.getAsJsonArray("event")
                        .forEach(e -> {
                            if (!KEEP_ALIVE.equals(e.getAsString())) {
                                events.add(e);
                            }
                        });
                if (events.isEmpty()) {
                    message.remove("event");
                } else {
                    message.add("event", events);
                }
            }
            if (!message.keySet()
                    .stream()
                    .allMatch("requestId"::equals)) {
                return message;
            }
        }
    }

    /** The message with its {@code storage} deciphered with the connection's key: a fixture names the values in clear. */
    private JsonObject storagePlain(JsonObject message) {
        if (message.get("storage") instanceof JsonObject storage) {
            for (var scope : storage.entrySet()) {
                for (var entry : scope.getValue()
                        .getAsJsonObject()
                        .entrySet()) {
                    entry.setValue(new JsonPrimitive(client.channelKey()
                            .decipher(entry.getValue()
                                    .getAsString())));
                }
            }
        }
        return message;
    }

    // :: What the client receives

    /** The message with its {@code storage} ciphered with the connection's key, as a host sends it. */
    private JsonObject storageCiphered(JsonObject message) {
        if (message.get("storage") instanceof JsonObject storage) {
            for (var scope : storage.entrySet()) {
                for (var entry : scope.getValue()
                        .getAsJsonObject()
                        .entrySet()) {
                    // a value that is no text goes as it is: the client refuses it
                    if (entry.getValue()
                            .isJsonPrimitive()
                            && entry.getValue()
                                    .getAsJsonPrimitive()
                                    .isString()) {
                        entry.setValue(new JsonPrimitive(client.channelKey()
                                .encipher(entry.getValue()
                                        .getAsString())));
                    }
                }
            }
        }
        return message;
    }

    /** {@code "$serverKey"}: a new P-256 public key, as a host makes one to answer the handshake. */
    private static JsonObject withServerKey(JsonObject message) {
        if (message.has("serverKey") && "$serverKey".equals(message.get("serverKey")
                .getAsString())) {
            message.addProperty("serverKey", ChannelCrypto.encodePublicKey(ChannelCrypto.newKeyPair()
                    .getPublic()));
        }
        return message;
    }

    // :: Matching (conformance/README.md)

    private String text(JsonElement element) {
        return substitute(element).getAsString();
    }

    /** {@code ${name}} stands for what was captured: as a whole value, its value; inside a string or a key, its text. */
    private JsonElement substitute(JsonElement element) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive()
                .isString()) {
            var value = element.getAsString();
            if (value.startsWith("${") && value.endsWith("}") && value.indexOf("${", 1) < 0) {
                var captured = captures.get(value.substring(2, value.length() - 1));
                assertNotNull("nothing captured as " + value, captured);
                return captured;
            }
            return new JsonPrimitive(substituteText(value));
        }
        if (element.isJsonObject()) {
            var copy = new JsonObject();
            element.getAsJsonObject()
                    .entrySet()
                    .forEach(e -> copy.add(substituteText(e.getKey()), substitute(e.getValue())));
            return copy;
        }
        if (element.isJsonArray()) {
            var copy = new JsonArray();
            element.getAsJsonArray()
                    .forEach(e -> copy.add(substitute(e)));
            return copy;
        }
        return element;
    }

    private String substituteText(String text) {
        var result = text;
        for (var captured : captures.entrySet()) {
            var value = captured.getValue();
            result = result.replace("${" + captured.getKey() + "}",
                    value.isJsonPrimitive() ? value.getAsString() : value.toString());
        }
        return result;
    }

    private void match(JsonElement expected, JsonElement actual, String path) {
        if (expected.isJsonPrimitive() && expected.getAsJsonPrimitive()
                .isString()) {
            var rule = expected.getAsString();
            if ("$any".equals(rule)) {
                assertTrue(path + " should be present", present(actual));
                return;
            }
            if ("$string".equals(rule)) {
                assertTrue(path + " should be a string, was " + actual, present(actual) && actual.isJsonPrimitive()
                        && actual.getAsJsonPrimitive()
                                .isString());
                return;
            }
            if ("$number".equals(rule)) {
                assertTrue(path + " should be a number, was " + actual, present(actual) && actual.isJsonPrimitive()
                        && actual.getAsJsonPrimitive()
                                .isNumber());
                return;
            }
            if (rule.startsWith("$capture:")) {
                assertTrue(path + " should be present", present(actual));
                captures.put(rule.substring("$capture:".length()), actual);
                return;
            }
            expected = substitute(expected);
        }
        if (expected.isJsonObject()) {
            assertTrue(path + " should be an object, was " + actual, present(actual) && actual.isJsonObject());
            for (var e : expected.getAsJsonObject()
                    .entrySet()) {
                var key = substituteText(e.getKey());
                var value = actual.getAsJsonObject()
                        .get(key);
                var at = path + "." + key;
                if (e.getValue()
                        .isJsonPrimitive() && "$absent".equals(e.getValue()
                                .getAsString())) {
                    assertTrue(at + " should be absent, was " + value, value == null);
                } else {
                    assertTrue(at + " should be present in " + actual, value != null);
                    if ("scopes".equals(key)) {
                        matchScopes(e.getValue(), value, at);
                    } else if ("releasedViews".equals(key)) {
                        assertEquals(at, asSet(substitute(e.getValue())), asSet(value));
                    } else {
                        match(e.getValue(), value, at);
                    }
                }
            }
            return;
        }
        if (expected.isJsonArray()) {
            assertTrue(path + " should be a list, was " + actual, present(actual) && actual.isJsonArray());
            var list = actual.getAsJsonArray();
            assertEquals(path + " size, was " + actual, expected.getAsJsonArray()
                    .size(), list.size());
            for (int i = 0; i < list.size(); i++) {
                match(expected.getAsJsonArray()
                        .get(i), list.get(i), path + "[" + i + "]");
            }
            return;
        }
        if (expected.isJsonPrimitive() && expected.getAsJsonPrimitive()
                .isNumber() && actual != null && actual.isJsonPrimitive() && actual.getAsJsonPrimitive()
                        .isNumber()) {
            assertEquals(path, expected.getAsDouble(), actual.getAsDouble(), 0.0);
            return;
        }
        assertEquals(path, expected, actual);
    }

    /** {@code scopes} matched by {@code #}: each expected scope against the one with its id, and as many. */
    private void matchScopes(JsonElement expected, JsonElement actual, String path) {
        assertTrue(path + " should be a list", actual.isJsonArray());
        assertEquals(path + " size", expected.getAsJsonArray()
                .size(), actual.getAsJsonArray()
                        .size());
        var byId = new HashMap<String, JsonElement>();
        actual.getAsJsonArray()
                .forEach(s -> byId.put(s.getAsJsonObject()
                        .get("#")
                        .getAsString(), s));
        for (var scope : expected.getAsJsonArray()) {
            var id = text(scope.getAsJsonObject()
                    .get("#"));
            var found = byId.get(id);
            assertNotNull(path + " has no scope " + id, found);
            match(scope, found, path + "[" + id + "]");
        }
    }

    private Set<String> asSet(JsonElement list) {
        var set = new HashSet<String>();
        list.getAsJsonArray()
                .forEach(e -> set.add(e.getAsString()));
        return set;
    }

    private static boolean present(JsonElement actual) {
        return actual != null && !(actual instanceof JsonNull);
    }

    // :: The fake socket

    /** Sockets the runner drives: it opens each a moment after the client asks, as a browser does. */
    private static final class FakeTransport implements Transport {

        final List<FakeSocket> sockets = new CopyOnWriteArrayList<>();
        final ExecutorService events = Executors.newSingleThreadExecutor();

        @Override
        public Socket open(URI uri, Listener listener) {
            var socket = new FakeSocket(listener);
            sockets.add(socket);
            events.execute(listener::onOpen);
            return socket;
        }

        FakeSocket current() {
            assertTrue("the client opened no socket", !sockets.isEmpty());
            return sockets.get(sockets.size() - 1);
        }

        boolean awaitSockets(int count, Duration wait) throws InterruptedException {
            long deadline = System.currentTimeMillis() + wait.toMillis();
            while (sockets.size() < count && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            return sockets.size() >= count;
        }
    }

    private static final class FakeSocket implements Transport.Socket {

        final LinkedBlockingQueue<String> sent = new LinkedBlockingQueue<>();
        final Transport.Listener listener;
        final List<String> closedBy = new ArrayList<>();

        FakeSocket(Transport.Listener listener) {
            this.listener = listener;
        }

        @Override
        public void send(String text) {
            if (closedBy.isEmpty()) {
                sent.add(text);
            }
        }

        /** A file's piece, kept as the host reads it: {@code {"binary": {"header", "base64"}}}, no bytes no base64. */
        @Override
        public void sendBinary(ByteBuffer frame) {
            if (!closedBy.isEmpty()) {
                return;
            }
            var bytes = new byte[frame.remaining()];
            frame.get(bytes);
            var data = ByteBuffer.wrap(bytes);
            var length = data.getInt();
            var header = JsonParser.parseString(new String(bytes, 4, length, StandardCharsets.UTF_8));
            var binary = new JsonObject();
            binary.add("header", header);
            if (bytes.length > 4 + length) {
                binary.addProperty("base64", Base64.getEncoder()
                        .encodeToString(Arrays.copyOfRange(bytes, 4 + length, bytes.length)));
            }
            var message = new JsonObject();
            message.add("binary", binary);
            sent.add(message.toString());
        }

        @Override
        public void close(int code, String reason) {
            closedBy.add("client");
        }

        /** A message of the host's: the client has handled it when this returns. */
        void receive(String text) {
            listener.onText(text);
        }

        void closedByHost(int code) {
            closedBy.add("host");
            listener.onClose(code);
        }

        void failed() {
            listener.onError(new IOException("the socket failed"));
        }
    }
}
