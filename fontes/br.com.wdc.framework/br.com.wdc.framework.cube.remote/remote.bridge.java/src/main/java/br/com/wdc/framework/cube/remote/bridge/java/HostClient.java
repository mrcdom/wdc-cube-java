package br.com.wdc.framework.cube.remote.bridge.java;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPair;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import br.com.wdc.framework.commons.security.ChannelCrypto;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.cube.remote.bridge.java.model.ChannelKey;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeMap;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeSnapshot;

/**
 * Main facade for connecting a Java program to the Host as a Shell: one page of the remote protocol, version
 * {@value #PROTOCOL} ({@code conformance/README.md} of the remote framework).
 * <p>
 * Usage:
 * <pre>{@code
 * var client = HostClient.connect("http://localhost:8080");   // the page started: its first screen is there
 * long id = client.submit("productList:1", 3, Map.of());       // a view's action: a click
 * HostResponse after = client.awaitResponseFor(id);
 * client.navigate(signedUri);                                  // back, to an address the host signed
 * ScopeSnapshot cart = client.scope("cart:1");
 * client.close();
 * }</pre>
 *
 * <h3>Protocol flow</h3>
 * <ol>
 *   <li>The tab's session id ({@code app_id} in its {@linkplain Options#withSessionStorage storage}), or a new one from
 *       {@code GET /api/session/init}</li>
 *   <li>WS connect {@code ws://host/dispatcher/{route}} (sub-protocol {@code wdc}): the id's route, the part before
 *       the dot, which opens nothing</li>
 *   <li>Handshake: {@code {"requestId": <last answered, -1>, "newPage": true, "path": ..., "clientKey":
 *       ..., "appId": <the whole id, which proves the session>, "protocol": 3}} -> {@code {"requestId", "serverKey", "protocol"}}; both ends derive the
 *       connection's key (ECDH P-256, HKDF-SHA256)</li>
 *   <li>The first message after it, with what the page keeps ({@code storage}): the page's start, {@code
 *       {"requestId": 0, "event": ["7b32e816a191:0:-1"], "7b32e816a191:0": {"p.path": path}}}, which the host answers
 *       with the first screen</li>
 *   <li>Submit: {@code {"requestId": N, "event": ["instanceId:eventCode"], "instanceId": {formData}}}; the keep-alive
 *       is the browser's event {@code 2}</li>
 * </ol>
 * <p>
 * A socket that drops is opened again, and what the host did not answer goes again; the requests are numbered from
 * {@code 0} with each page. A navigation whose loads are still pending is held until they are answered, for at most a
 * second: its message, and those after it, reach the scopes and the waits ({@link #awaitResponseFor},
 * {@link #awaitUntil}) together. A page the host refuses (another protocol version, a session taken over by another
 * client) stops ({@link #isOutdated()}), and says why in the browser's {@code alertMessage}.
 */
public final class HostClient implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(HostClient.class);

    /**
     * The instanceId of the browser scope — the root of the server-side view composition tree.
     * Use {@code scope(BROWSER_VSID)} to read the browser scope directly.
     */
    public static final String BROWSER_VSID = HostClientSession.BROWSER_VSID;

    /** The version of the remote protocol this client speaks. */
    public static final int PROTOCOL = HostClientSession.PROTOCOL;

    /** What the user is told when the host does not speak this client's version. */
    public static final String OUTDATED_MESSAGE = "This page is out of date. Reload it to continue.";

    /** What the user is told when the client cannot make its key: the session can't be secured. */
    public static final String INSECURE_MESSAGE = "This page needs a secure connection (HTTPS) to work.";

    /** What the user is told when another connection took this page's session over. */
    public static final String TAKEN_OVER_MESSAGE =
            "This page was opened in another tab or window. Reload it to continue here.";

    @SuppressWarnings("java:S1075") // Protocol-defined path, not deployment-specific
    private static final String SESSION_INIT_PATH = "/api/session/init";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

    private static final Gson GSON = new Gson();

    private static final TypeToken<Map<String, Object>> MAP_TYPE = new TypeToken<>() {};

    /** How a page starts: where, with what it keeps, and what it does on a reload. */
    public static final class Options {

        private final String serverUrl;
        private String path = "/";
        private ClientStorage sessionStorage;
        private ClientStorage persistentStorage;
        private Runnable onReload;
        private Duration reconnectStep = Duration.ofSeconds(2);
        private Duration reconnectMax = Duration.ofMinutes(2);
        private String outdatedMessage = OUTDATED_MESSAGE;
        private String insecureMessage = INSECURE_MESSAGE;
        private String takenOverMessage = TAKEN_OVER_MESSAGE;
        private Transport transport = Transport.JDK;
        private Supplier<KeyPair> keyPairs = ChannelCrypto::newKeyPair;
        private Supplier<String> sessionIds;
        private Supplier<ClientLocale> locale = HostClient::systemLocale;

        /** @param serverUrl base URL of the Host server (e.g., {@code http://localhost:8080}) */
        public Options(String serverUrl) {
            this.serverUrl = serverUrl.endsWith("/") ? serverUrl.substring(0, serverUrl.length() - 1) : serverUrl;
        }

        /** The address the page starts at: one the host signed (a {@code uri} it sent), or {@code "/"}. */
        public Options withPath(String path) {
            this.path = path == null || path.isBlank() ? "/" : path;
            return this;
        }

        /**
         * What the tab keeps (the protocol's {@code session} scope), which outlives a reload: the session id is kept
         * there too, apart from what goes to the host. A {@link MapClientStorage} by default.
         */
        public Options withSessionStorage(ClientStorage sessionStorage) {
            this.sessionStorage = sessionStorage;
            return this;
        }

        /**
         * What the client keeps across visits (the protocol's {@code persistent} scope; its {@link ClientStorage#secure()}
         * view, the {@code persistent-secure} one). A {@link MapClientStorage} by default.
         */
        public Options withPersistentStorage(ClientStorage persistentStorage) {
            this.persistentStorage = persistentStorage;
            return this;
        }

        /** What a reload of the page does; by default the client starts the page again, on a new socket. */
        public Options withOnReload(Runnable onReload) {
            this.onReload = onReload;
            return this;
        }

        /** The wait before the n-th reconnection in a row: {@code min(step·n, max)}; 2 s and 2 min by default. */
        public Options withReconnectDelay(Duration step, Duration max) {
            this.reconnectStep = step;
            this.reconnectMax = max;
            return this;
        }

        /** The texts of the browser's alert when the page stops, in the user's language; English by default. */
        public Options withMessages(String outdated, String insecure, String takenOver) {
            this.outdatedMessage = outdated;
            this.insecureMessage = insecure;
            this.takenOverMessage = takenOver;
            return this;
        }

        /**
         * The language and time zone the page tells the host, read before each message; by default the JVM's
         * ({@link Locale#getDefault()}, {@link ZoneId#systemDefault()}).
         */
        public Options withLocale(Supplier<ClientLocale> locale) {
            this.locale = locale != null ? locale : () -> ClientLocale.UNKNOWN;
            return this;
        }

        Options withTransport(Transport transport) {
            this.transport = transport;
            return this;
        }

        Options withKeyPairs(Supplier<KeyPair> keyPairs) {
            this.keyPairs = keyPairs;
            return this;
        }

        Options withSessionIds(Supplier<String> sessionIds) {
            this.sessionIds = sessionIds;
            return this;
        }
    }

    private final String serverUrl;
    private final HostClientSession session;
    private final ScopeMap scopes;

    private HostClient(String serverUrl, HostClientSession session) {
        this.serverUrl = serverUrl;
        this.session = session;
        this.scopes = session.scopes();
    }

    /** The JVM's language and time zone. */
    public static ClientLocale systemLocale() {
        var language = Locale.getDefault().toLanguageTag();
        var timeZone = ZoneId.systemDefault().getId();
        return new ClientLocale(language, timeZone);
    }

    // :: Factory

    /**
     * Starts a page and returns at once: the client connects, and keeps connecting, on its own. The page's start goes
     * as soon as the host answers the handshake; {@link #awaitResponseFor}({@link #startRequestId()}) waits for its
     * answer.
     */
    public static HostClient open(Options options) {
        Supplier<String> sessionIds = options.sessionIds != null ? options.sessionIds : () -> newSessionId(options.serverUrl);
        var config = new HostClientSession.Config(options.serverUrl, options.path,
                options.sessionStorage != null ? options.sessionStorage : new MapClientStorage(),
                options.persistentStorage != null ? options.persistentStorage : new MapClientStorage(),
                options.onReload, options.transport, options.keyPairs, sessionIds, options.reconnectStep,
                options.reconnectMax, options.outdatedMessage, options.insecureMessage, options.takenOverMessage,
                options.locale);
        var session = new HostClientSession(config);
        var client = new HostClient(options.serverUrl, session);
        LOG.info("Connecting to {}", options.serverUrl);
        session.start();
        return client;
    }

    /**
     * Connects to the Host at the given base URL (e.g. {@code http://localhost:8080}) and returns once the page's
     * start is answered: its first screen is in the scopes.
     *
     * @throws IOException          if the host refuses the page, or does not answer in time
     * @throws InterruptedException if interrupted during connection
     */
    public static HostClient connect(String serverUrl) throws IOException, InterruptedException {
        return connect(new Options(serverUrl));
    }

    /**
     * {@link #connect(String)}, with what the client keeps across visits: it goes to the host with the page's start,
     * so the server can restore the user's session (auto-login via persistent token).
     */
    public static HostClient connect(String serverUrl, ClientStorage persistentStorage)
            throws IOException, InterruptedException {
        return connect(new Options(serverUrl).withPersistentStorage(persistentStorage));
    }

    /** {@link #open} that returns once the page's start is answered. */
    public static HostClient connect(Options options) throws IOException, InterruptedException {
        var client = open(options);
        long deadline = System.currentTimeMillis() + DEFAULT_TIMEOUT.toMillis();
        while (client.session.receiveFor(client.startRequestId(), Duration.ofMillis(100)) == null) {
            if (client.isOutdated() || System.currentTimeMillis() >= deadline) {
                var why = client.isOutdated() ? "The host refused the page"
                        : "The host did not answer the page's start";
                client.close();
                throw new IOException(why + " (" + options.serverUrl + ")");
            }
        }
        LOG.info("Connected");
        return client;
    }

    /** Asks the host for a session id ({@code GET /api/session/init}). */
    private static String newSessionId(String serverUrl) {
        try {
            var http = HttpClient.newHttpClient();
            var req = HttpRequest.newBuilder()
                    .uri(URI.create(serverUrl + SESSION_INIT_PATH))
                    .timeout(DEFAULT_TIMEOUT)
                    .GET()
                    .build();
            var resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("Session init failed with HTTP " + resp.statusCode());
            }
            Map<String, Object> initData = GSON.fromJson(resp.body(), MAP_TYPE.getType());
            return initData.get("appId") instanceof String appId ? appId : null;
        } catch (IOException failed) {
            throw new IllegalStateException("Session init failed: " + failed.getMessage(), failed);
        } catch (InterruptedException interrupted) {
            Thread.currentThread()
                    .interrupt();
            throw new IllegalStateException("Session init interrupted", interrupted);
        }
    }

    // :: Navigation

    /** The request of the page's start (the browser's event {@code -1}): the host answers it with the first screen. */
    public long startRequestId() {
        return session.startRequestId();
    }

    /**
     * Moves the history to {@code path}, as a browser's back and forward do (event {@code -2}): the host navigates
     * there, and only what changed goes back. Blocks until the host answers.
     * <p>
     * {@code path} is an address the host signed: a {@code uri} it sent ({@link #uri()}, {@link HostResponse#uri()}).
     * One it did not sign is refused, and the host stays where it is. To go somewhere new, fire the action that goes
     * there, as a user's click does.
     *
     * @return the host's answer; {@code null} when the page stopped or is not connected (from a drop until a
     *         handshake is answered), and the history did not move
     */
    public HostResponse navigate(String path) throws InterruptedException, TimeoutException {
        long reqId = session.navigate(path);
        LOG.debug("history -> requestId={}, path={}", reqId, path);
        return reqId < 0 ? null : awaitResponseFor(reqId);
    }

    /** The last address the host sent, signed: where its history is; {@code null} before the first. */
    public String uri() {
        return session.uri();
    }

    /**
     * Whether the page stopped: the host refused this client's version, the client could not make its key, or another
     * connection took the session over. Nothing more is sent; the browser's {@code alertMessage} says why, and its OK
     * (event {@code 1} of the browser) reloads the page.
     */
    public boolean isOutdated() {
        return session.isOutdated();
    }

    // :: Event submission

    /**
     * Sets what the user typed in a field of a view's form; it goes with the next event. A {@link #secret} value
     * travels ciphered.
     */
    public void setFormField(String instanceId, String name, Object value) {
        session.setFormField(instanceId, name, value);
    }

    /**
     * Holds what the user typed in a field of a view's form as its scope's value of it ({@code null} none), so a value
     * the host writes back that differs from it is a change ({@code EventSink.state} of the generated contract).
     */
    public void setScopeField(String instanceId, String name, Object value) {
        session.setScopeField(instanceId, name, value);
    }

    /**
     * Keeps the files the user chose — each a {@link java.nio.file.Path} or a {@link java.io.File} — until the host
     * reads them, and tells what an event sends of each (its id, name, size and type): a generated emitter's
     * {@code EventSink.chooseFiles} calls it.
     */
    public List<Map<String, Object>> chooseFiles(List<?> files) {
        return session.chooseFiles(files);
    }

    /**
     * The address of a download a scope carries ({@code {"name", "type", "url"}}), from the session's dispatcher
     * address; {@code null} for none.
     */
    public String downloadUrl(Map<String, Object> download) {
        return session.downloadUrl(download);
    }

    /** A form value that goes ciphered with the key of the socket its request goes on (a password). */
    public static SecretValue secret(String clearText) {
        return new SecretValue(clearText);
    }

    /**
     * Sends an event to the given view instance and returns the {@code requestId} used.
     * <p>
     * The caller is responsible for awaiting the response via {@link #awaitResponseFor(long)}
     * (which skips intermediate messages) or {@link #awaitResponse()} (which returns the
     * very next queued message).
     *
     * @param instanceId  the view instance ID (e.g., {@code "productList:1"})
     * @param eventCode   the numeric event code defined on the presenter
     * @param formData    field values for the event (may be empty); a {@link SecretValue} goes ciphered
     * @return the requestId used for this submission (use with {@link #awaitResponseFor}); {@code -1} when the page
     *         stopped or is not connected (from a drop until a handshake is answered), and nothing went out
     */
    public long submit(String instanceId, int eventCode, Map<String, Object> formData) {
        long reqId = session.submit(instanceId, eventCode, formData);
        LOG.debug("submit -> requestId={}, instanceId={}, event={}", reqId, instanceId, eventCode);
        return reqId;
    }

    // :: Response handling

    /**
     * Blocks until the next server message is drawn (default 10-second timeout).
     * Returns <em>any</em> queued message — intermediate or final, a handshake's answer included.
     *
     * @return the parsed response, never {@code null}
     * @throws TimeoutException if no response arrives within the default timeout
     */
    public HostResponse awaitResponse() throws InterruptedException, TimeoutException {
        return awaitResponse(DEFAULT_TIMEOUT);
    }

    /**
     * Blocks until the next server message arrives or the timeout elapses.
     * Returns <em>any</em> queued message — intermediate or final.
     *
     * @throws TimeoutException if no response arrives within {@code timeout}
     */
    public HostResponse awaitResponse(Duration timeout) throws InterruptedException, TimeoutException {
        HostResponse response = session.receive(timeout);
        if (response == null) {
            throw new TimeoutException("No response from Host within " + timeout.toMillis() + "ms");
        }
        return response;
    }

    /**
     * Blocks until a server message that answers the given {@code requestId} arrives — its {@code requestId} is that
     * one or a later one: the host's answer covers every request up to it — (default 10-second timeout), skipping any
     * intermediate messages.
     * <p>
     * Intermediate messages (no {@code requestId} or an earlier one) are discarded
     * from the caller's perspective — they are already applied to the
     * shared {@link ScopeMap} by the WebSocket listener.
     *
     * @throws TimeoutException if the matching response does not arrive within the default timeout
     */
    public HostResponse awaitResponseFor(long requestId) throws InterruptedException, TimeoutException {
        return awaitResponseFor(requestId, DEFAULT_TIMEOUT);
    }

    /**
     * Blocks until a server message that answers the given {@code requestId} arrives
     * or the timeout elapses, skipping intermediate messages.
     *
     * @throws TimeoutException if the matching response does not arrive within {@code timeout}
     */
    public HostResponse awaitResponseFor(long requestId, Duration timeout) throws InterruptedException, TimeoutException {
        HostResponse response = session.receiveFor(requestId, timeout);
        if (response == null) {
            throw new TimeoutException(
                    "No response for requestId=" + requestId + " from Host within " + timeout.toMillis() + "ms");
        }
        return response;
    }

    /**
     * Blocks until {@code condition} holds over the scopes received, reading the messages as they arrive (default
     * 10-second timeout). For work the host finishes after answering the request that started it, such as a sign-in
     * that answers at once and navigates when the credentials are checked.
     *
     * @throws TimeoutException if the condition does not hold within the timeout
     */
    public void awaitUntil(BooleanSupplier condition) throws InterruptedException, TimeoutException {
        awaitUntil(condition, DEFAULT_TIMEOUT);
    }

    /** {@link #awaitUntil(BooleanSupplier)} with a timeout of its own. */
    public void awaitUntil(BooleanSupplier condition, Duration timeout) throws InterruptedException, TimeoutException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (!condition.getAsBoolean()) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0 || session.receive(Duration.ofMillis(remaining)) == null) {
                if (condition.getAsBoolean()) {
                    return;
                }
                throw new TimeoutException("Condition not met within " + timeout.toMillis() + "ms");
            }
        }
    }

    /** The messages read from the sockets and handled, held ones included. */
    long messagesRead() {
        return session.messagesRead();
    }

    // :: Scope access

    /**
     * Returns the current snapshot of the given view instance, or {@code null} if not present.
     */
    public ScopeSnapshot scope(String instanceId) {
        return scopes.get(instanceId);
    }

    /**
     * Returns the snapshots of all currently active scopes.
     */
    public Collection<ScopeSnapshot> allScopes() {
        return scopes.all();
    }

    /**
     * Returns the snapshots of all active scopes of the given classId.
     * <p>
     * Useful when a presenter spawns multiple instances (e.g., several {@code productList} views).
     * Matches any instanceId with the pattern {@code "classId:N"}.
     *
     * @param classId the view class ID (e.g., {@code "productList"}, {@code "cart"})
     */
    public Collection<ScopeSnapshot> scopesByClass(String classId) {
        return scopes.allByClassId(classId);
    }

    /**
     * Creates a typed presenter client for a known {@code instanceId}.
     * <p>
     * Use this when you already know the exact instanceId from the view composition
     * (e.g., from a parent presenter's {@code contentViewId} field) rather than
     * searching by class ID.
     *
     * @param instanceId    the exact view instance ID (e.g., {@code "48b693f67410:6"})
     * @param presenterType the presenter client class to instantiate
     */
    public <T extends AbstractPresenterClient> T presenterByInstanceId(
            String instanceId, Class<T> presenterType) {
        try {
            return presenterType.getConstructor(HostClient.class, String.class)
                    .newInstance(this, instanceId);
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(
                    presenterType.getSimpleName() + " must have a public (HostClient, String) constructor", e);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to instantiate " + presenterType.getSimpleName(), e);
        }
    }

    /**
     * Returns the presenter currently shown as the top-level page by following the
     * view composition chain: {@code browser → frame → page}.
     * <p>
     * The browser scope ({@code 7b32e816a191:0}) holds a {@code contentViewId}
     * pointing to the frame/shell view, which in turn holds a {@code contentViewId}
     * pointing to the active page (login, home, etc.).
     *
     * @param presenterType the expected presenter type at the page level
     * @return the typed presenter, or {@link Optional#empty()} if the chain is incomplete
     */
    public <T extends AbstractPresenterClient> Optional<T> currentPagePresenter(Class<T> presenterType) {
        var browserScope = scopes.get(BROWSER_VSID);
        if (browserScope == null) return Optional.empty();
        var frameId = browserScope.getString("contentViewId");
        if (frameId == null) return Optional.empty();
        var frameScope = scopes.get(frameId);
        if (frameScope == null) return Optional.empty();
        var pageId = frameScope.getString("contentViewId");
        if (pageId == null) return Optional.empty();
        return Optional.of(presenterByInstanceId(pageId, presenterType));
    }

    /**
     * Instantiates one {@code presenterType} per matching instanceId using the
     * {@code (HostClient client, String vsid)} constructor convention.
     *
     * @param classId       the view class ID (e.g., {@code CartPresenterClient.CLASS_ID})
     * @param presenterType the presenter client class to instantiate
     */
    public <T extends AbstractPresenterClient> List<T> presentersByClass(
            String classId, Class<T> presenterType) {
        try {
            var ctor = presenterType.getConstructor(HostClient.class, String.class);
            var result = new ArrayList<T>();
            for (var vs : scopes.allByClassId(classId)) {
                result.add(ctor.newInstance(this, vs.instanceId()));
            }
            return result;
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(
                    presenterType.getSimpleName() + " must have a public (HostClient, String) constructor", e);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to instantiate " + presenterType.getSimpleName(), e);
        }
    }

    /**
     * Returns an {@link Optional} containing the first active presenter client for the given classId,
     * or {@link Optional#empty()} if none is found.
     *
     * @param classId       the view class ID (e.g., {@code CartPresenterClient.CLASS_ID})
     * @param presenterType the presenter client class to instantiate
     */
    public <T extends AbstractPresenterClient> Optional<T> firstPresenterByClass(
            String classId, Class<T> presenterType) {
        try {
            var ctor = presenterType.getConstructor(HostClient.class, String.class);
            return scopes.allByClassId(classId).stream()
                    .findFirst()
                    .map(vs -> {
                        try {
                            return ctor.newInstance(this, vs.instanceId());
                        } catch (ReflectiveOperationException e) {
                            throw new RuntimeException("Failed to instantiate " + presenterType.getSimpleName(), e);
                        }
                    });
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(
                    presenterType.getSimpleName() + " must have a public (HostClient, String) constructor", e);
        }
    }

    /**
     * The key of the current socket, {@code null} before its handshake is answered. A form value to cipher goes as a
     * {@link #secret}, ciphered with the key of the socket its request goes on.
     */
    public ChannelKey channelKey() {
        return session.channelKey();
    }

    /**
     * What the tab keeps ({@link Options#withSessionStorage}): the protocol's {@code session} scope, kept up to date
     * with what the host changes in it.
     */
    public ClientStorage clientSessionStore() {
        return session.sessionStore();
    }

    /**
     * What the client keeps across visits ({@link Options#withPersistentStorage}): the protocol's {@code persistent}
     * scope, and {@code persistent-secure} in its secure view, kept up to date with what the host changes in them.
     */
    public ClientStorage clientPersistentStore() {
        return session.persistentStore();
    }

    // :: Dev utilities

    /**
     * Calls the {@code POST /__dev/db-reset} endpoint to reset the database to a known seed state.
     * <p>
     * Only works when the server is running with {@code server.devMode=true}.
     * Intended for scenario/integration runners that need a predictable initial state.
     *
     * @throws IOException          if the HTTP request fails
     * @throws InterruptedException if interrupted
     * @throws IllegalStateException if the server returns a non-200 status
     */
    public void resetDb() throws IOException, InterruptedException {
        var http = HttpClient.newHttpClient();
        var req = HttpRequest.newBuilder()
                .uri(URI.create(serverUrl + "/__dev/db-reset"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        var resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new IllegalStateException(
                    "DB reset failed with HTTP " + resp.statusCode() + ": " + resp.body());
        }
        LOG.info("DB reset completed");
    }

    // :: Lifecycle

    @Override
    public void close() {
        session.close();
    }
}
