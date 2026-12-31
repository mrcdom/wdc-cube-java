package br.com.wdc.framework.cube.remote.bridge.java;

import java.net.URI;
import java.security.KeyPair;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;

import br.com.wdc.framework.commons.security.ChannelCrypto;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.cube.remote.bridge.java.model.ChannelKey;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeMap;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeSnapshot;

/**
 * The client side of the remote protocol, version {@value #PROTOCOL}, for one page: the session id, the handshake of
 * each socket, the requests waiting for the host, the reconnection, the hold of a pending navigation, what the page
 * keeps, and the scopes the host sends ({@code conformance/README.md} of the remote framework).
 * <p>
 * The page's requests are numbered from {@code 0} and wait in a queue until the host says it ran them: every message
 * carries the last {@code requestId} it holds, and the requests not sent yet go together in one message. Each socket
 * starts with the handshake ({@code clientKey}, the last request seen answered, whether the page is new, its address);
 * nothing else goes on it before the host answers. Right after the answer the first message goes, with what the page
 * keeps ({@code storage}): the requests from the first one the host did not run, or the keep-alive (event
 * {@code 7b32e816a191:0:2}) when none waits. The keep-alive goes again every {@link #KEEP_ALIVE_INTERVAL}.
 * <p>
 * A socket that drops is one failed attempt, shown on the client's copy of the browser's scope ({@code error}:
 * {@code numAttempt}, {@code delay}); the next one opens after {@code min(step·n, max)}, and the count starts again
 * once the host answers past a handshake. Close {@value #CLOSE_SESSION_INVALID}: the page forgets its session id and
 * reloads, once ({@value #RELOADED_KEY} in the tab's storage), and is out of date if that one is refused too;
 * {@value #CLOSE_UNSUPPORTED_PROTOCOL}, an {@code unsupported-protocol} answer, {@value #CLOSE_SESSION_REPLACED} or a
 * key it cannot make stop the page: nothing more goes out, and the browser's {@code alertMessage} says why.
 * <p>
 * A message that brings {@code "pending": true} and a {@code uri} is held, with every message after it, until one
 * comes without {@code "pending": true}, {@link #HOLD_LIMIT} passes or the socket ends; then they are drawn in order:
 * the scopes, the address and the released views of each, and each goes to the inbound queue the waits read.
 * <p>
 * Every change of state happens under one lock: the socket's callbacks, the timers and the caller's submits.
 */
final class HostClientSession {

    private static final Logger LOG = LoggerFactory.getLogger(HostClientSession.class);

    static final String BROWSER_VSID = "7b32e816a191:0";

    /** The version of the remote protocol this client speaks. */
    static final int PROTOCOL = 3;

    /** The browser's codes: the page's start, a move of the history, the alert's OK, the keep-alive. */
    static final int START = -1;
    static final int HISTORY = -2;
    static final int ALERT_OK = 1;
    static final int KEEP_ALIVE = 2;

    static final int CLOSE_SESSION_INVALID = 4001;
    static final int CLOSE_UNSUPPORTED_PROTOCOL = 4002;
    static final int CLOSE_SESSION_REPLACED = 4004;

    /** The tab's session id, in its storage. */
    static final String SESSION_ID_KEY = "app_id";

    /** Set in the tab before reloading for a refused session (4001); cleared once the host answers a handshake. */
    static final String RELOADED_KEY = "app_reloaded_for_session";

    /** The prefix of the entries a secure view keeps, ciphered at rest, in its plain storage. */
    private static final String SECURE_PREFIX = "_sec.";

    /** The scopes of the protocol's {@code storage}. */
    static final String SESSION = "session";
    static final String PERSISTENT = "persistent";
    static final String PERSISTENT_SECURE = "persistent-secure";

    /** How often the keep-alive goes to the host. */
    static final Duration KEEP_ALIVE_INTERVAL = Duration.ofSeconds(15);

    /** The longest a message is held while the loads its screen waits for are on their way. */
    static final Duration HOLD_LIMIT = Duration.ofMillis(1000);

    private static final Gson GSON = new GsonBuilder()
            .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE)
            .create();

    private static final TypeToken<Map<String, Object>> MAP_TYPE = new TypeToken<>() {};

    /** What a session is made with. */
    record Config(String serverUrl, String path, ClientStorage sessionStore, ClientStorage persistentStore,
            Runnable onReload, Transport transport, Supplier<KeyPair> keyPairs, Supplier<String> sessionIds,
            Duration reconnectStep, Duration reconnectMax, String outdatedMessage, String insecureMessage,
            String takenOverMessage, Supplier<ClientLocale> locale) {
    }

    private final Config config;
    private final Object lock = new Object();
    private final ScopeMap scopeMap = new ScopeMap();
    private final LinkedBlockingQueue<HostResponse> inbound = new LinkedBlockingQueue<>();
    private final AtomicLong messagesRead = new AtomicLong();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        var t = new Thread(r, "host-client-timer");
        t.setDaemon(true);
        return t;
    });

    // :: The page

    /** The session id; {@code null} until the tab has one. */
    private String id;

    /** The files the user chose, until the host reads them. */
    private final ClientFiles clientFiles = new ClientFiles();
    private boolean fetchingId;
    /** The page's address, which the handshake says and a Back moves. */
    private String path;
    /** The last address the host sent, signed; {@code null} before the first. */
    private volatile String uri;
    /** What the user typed since the last request, by view. */
    private Map<String, Map<String, Object>> formMap = new LinkedHashMap<>();
    /** The requests the host has not said it ran, by id: each {@code {"event": [...], <vsid>: {form}}}. */
    private final TreeMap<Long, Map<String, Object>> requests = new TreeMap<>();
    private long requestCount;
    private long lastSentRequestId = -1;
    private long lastProcessedId = -1;
    /** The request of the page's start. */
    private long startRequestId;
    /** The request of the last Back or Forward whose answer has not been drawn; {@code null} when none waits. */
    private Long historyRequestId;
    /** Whether the host answered a handshake of this page, on any of its sockets. */
    private boolean pageAnswered;
    /**
     * Whether the page is not connected: from the moment its socket drops until a handshake is answered. Meanwhile
     * the page takes no event of its views, and no Back: nothing the user did then runs later. A page that never
     * connected yet is not down: its start waits for the first connection.
     */
    private boolean down;
    /** Whether the page stopped: nothing more goes out. */
    private volatile boolean outdated;
    private volatile boolean closed;

    // :: The socket

    private Transport.Socket socket;
    /** Counts the sockets: what an older one tells is not heard. */
    private int generation;
    private boolean helloSent;
    private boolean helloAnswered;
    /** Whether the next message goes with what the page keeps: the first after an answered handshake. */
    private boolean storageDue;
    /** The language and time zone the last message told on this socket; {@code null} before the first. */
    private ClientLocale localeSent;
    private KeyPair keyPair;
    private volatile ChannelKey key;
    private ScheduledFuture<?> keepAlive;

    // :: Reconnection

    private int attempts;
    private ScheduledFuture<?> retry;

    // :: Hold of a pending navigation

    /** The messages held, in the order they came; {@code null} when nothing is held. */
    private List<Map<String, Object>> held;
    private ScheduledFuture<?> holdTimer;

    HostClientSession(Config config) {
        this.config = config;
    }

    // :: Life

    /** Starts the page: it asks for its address (the browser's start) and connects. */
    void start() {
        synchronized (lock) {
            scopeMap.clear();
            scopeMap.setField(BROWSER_VSID, "contentViewId", null);
            path = config.path();
            // straight into the form: the page starts at its address also while it is down
            formMap.computeIfAbsent(BROWSER_VSID, any -> new LinkedHashMap<>())
                    .put("p.path", path);
            startRequestId = submitLocked(BROWSER_VSID, START, null);
            ensureConnected();
        }
    }

    /** Starts the page again, as a reload does: a new page, on the session id the tab keeps (or a new one). */
    private void restart() {
        synchronized (lock) {
            dropSocket();
            cancel(retry);
            retry = null;
            attempts = 0;
            dropHeld();
            requests.clear();
            formMap = new LinkedHashMap<>();
            requestCount = 0;
            lastSentRequestId = -1;
            lastProcessedId = -1;
            historyRequestId = null;
            pageAnswered = false;
            down = false;
            outdated = false;
            uri = null;
            id = null;
        }
        start();
    }

    void close() {
        synchronized (lock) {
            closed = true;
            drawHeld();
            cancel(retry);
            if (socket != null) {
                socket.close(1000, "bye");
            }
            dropSocket();
        }
        timer.shutdownNow();
        clientFiles.close();
    }

    /** Keeps the files the user chose, until the host reads them, and tells what an event sends of each. */
    List<Map<String, Object>> chooseFiles(List<?> files) {
        synchronized (lock) {
            if (down) {
                return List.of(); // no event of the page goes while it is not connected, nor the files it would send
            }
        }
        return clientFiles.choose(files);
    }

    /** The address of a download the host offers ({@code {"name", "type", "url"}}), or {@code null} for none. */
    String downloadUrl(Map<String, Object> download) {
        synchronized (lock) {
            if (download == null || !(download.get("url") instanceof String url) || id == null) {
                return null;
            }
            return URI.create(config.serverUrl() + "/dispatcher/" + routeOf(id) + "/")
                    .resolve(url)
                    .toString();
        }
    }

    /** Opens a socket, unless one is open or opening; the session id first, when the tab has none. */
    private void ensureConnected() {
        if (closed || outdated || socket != null) {
            return;
        }
        if (id == null) {
            id = config.sessionStore().get(SESSION_ID_KEY);
        }
        if (id == null) {
            if (!fetchingId) {
                fetchingId = true;
                timer.execute(() -> fetchSessionId(1000));
            }
            return;
        }
        openSocket();
    }

    /** Asks the host for a session id; one that does not answer is asked again, waiting longer each time. */
    private void fetchSessionId(long wait) {
        String fetched = null;
        try {
            fetched = config.sessionIds().get();
        } catch (RuntimeException failed) {
            LOG.warn("No session id from the host: {}", failed.getMessage());
        }
        synchronized (lock) {
            if (closed) {
                return;
            }
            if (fetched == null || fetched.isEmpty()) {
                timer.schedule(() -> fetchSessionId(Math.min(wait * 2, 30_000)), wait, TimeUnit.MILLISECONDS);
                return;
            }
            fetchingId = false;
            id = fetched;
            config.sessionStore().set(SESSION_ID_KEY, fetched);
            ensureConnected();
        }
    }

    private void openSocket() {
        int gen = ++generation;
        helloSent = false;
        helloAnswered = false;
        storageDue = false;
        key = null;
        keyPair = null;
        // the id's route only, which opens nothing: the handshake proves the session with the whole id
        var wsUrl = config.serverUrl().replaceFirst("^http", "ws") + "/dispatcher/" + routeOf(id);
        LOG.debug("Connecting to {}", wsUrl);
        socket = config.transport().open(URI.create(wsUrl), new SocketListener(gen));
    }

    /** The route of a session id: its part before the dot, which a socket's path and a download's address carry. */
    static String routeOf(String sessionId) {
        var dot = sessionId.indexOf('.');
        return dot < 0 ? sessionId : sessionId.substring(0, dot);
    }

    /** Whether a message answers the hello: the host's key, this client's version and the last request it ran. */
    private static boolean answersHandshake(Map<String, Object> message) {
        return message.get("serverKey") instanceof String serverKey && !serverKey.isEmpty()
                && message.get("protocol") instanceof Number version && version.intValue() == PROTOCOL
                && message.get("requestId") instanceof Number;
    }

    /** Forgets the socket: what it tells from now on is not heard. */
    private void dropSocket() {
        generation++;
        socket = null;
        helloSent = false;
        helloAnswered = false;
        storageDue = false;
        cancel(keepAlive);
        keepAlive = null;
    }

    // :: The socket's events

    private void opened() {
        try {
            keyPair = config.keyPairs().get();
        } catch (RuntimeException noCrypto) {
            // without a key the session can't be secured, and a host refuses a handshake without one
            LOG.warn("No key pair: the session cannot be secured", noCrypto);
            stop(config.insecureMessage());
            socket.close(1000, "insecure");
            dropSocket();
            return;
        }
        var hello = new LinkedHashMap<String, Object>();
        hello.put("requestId", lastProcessedId);
        hello.put("newPage", !pageAnswered);
        hello.put("path", path);
        hello.put("clientKey", ChannelCrypto.encodePublicKey(keyPair.getPublic()));
        hello.put("appId", id);
        hello.put("protocol", PROTOCOL);
        send(hello);
        helloSent = true;
        // the attempt stays, with no time left, until the handshake is answered: until then the page takes no event
        var browser = scopeMap.get(BROWSER_VSID);
        if (browser != null && browser.getMap("error") instanceof Map<String, Object> error
                && error.get("delay") instanceof Number left && left.longValue() != 0) {
            var shown = new LinkedHashMap<String, Object>();
            shown.put("numAttempt", attempts);
            shown.put("delay", 0L);
            scopeMap.setField(BROWSER_VSID, "error", shown);
        }
    }

    private void closed(int code) {
        drawHeld();
        if (code == CLOSE_SESSION_INVALID) {
            dropSocket();
            sessionInvalid();
            return;
        }
        if (code == CLOSE_SESSION_REPLACED) {
            stop(config.takenOverMessage());
        } else if (code == CLOSE_UNSUPPORTED_PROTOCOL && !outdated) {
            stop(config.outdatedMessage());
        }
        disconnected();
    }

    /** The socket is gone: one failed attempt, and another socket after a while, unless the page stopped. */
    private void disconnected() {
        drawHeld();
        dropSocket();
        // a page a handshake answered is down, and what its views set for an event that has not gone is dropped, with
        // the files it names; a page never answered is not down: its start waits for the first connection
        if (pageAnswered) {
            down = true;
            clientFiles.forgetIn(formMap);
            formMap = new LinkedHashMap<>();
        }
        if (outdated || closed) {
            return;
        }
        attempts++;
        long delay = Math.min(config.reconnectStep()
                .toMillis() * attempts,
                config.reconnectMax()
                        .toMillis());
        var error = new LinkedHashMap<String, Object>();
        error.put("numAttempt", attempts);
        error.put("delay", delay);
        scopeMap.setField(BROWSER_VSID, "error", error);
        cancel(retry);
        retry = timer.schedule(() -> {
            synchronized (lock) {
                retry = null;
                ensureConnected();
            }
        }, delay, TimeUnit.MILLISECONDS);
    }

    /**
     * The host does not accept this session: the tab forgets its id and the page reloads, to take another; refused
     * again before the host answered a handshake, the page is out of date instead of reloading forever.
     */
    private void sessionInvalid() {
        var store = config.sessionStore();
        store.remove(SESSION_ID_KEY);
        id = null;
        if (store.get(RELOADED_KEY) != null) {
            store.remove(RELOADED_KEY);
            stop(config.outdatedMessage());
            return;
        }
        store.set(RELOADED_KEY, "1");
        reload();
    }

    private void reload() {
        var onReload = config.onReload();
        if (onReload != null) {
            onReload.run();
        } else {
            timer.execute(this::restart);
        }
    }

    /** The page can't go on ({@link #isOutdated()}): nothing more is sent, and the browser's alert says why. */
    private void stop(String message) {
        outdated = true;
        cancel(keepAlive);
        keepAlive = null;
        var alert = new LinkedHashMap<String, Object>();
        alert.put("id", -1L);
        alert.put("args", List.of(message));
        scopeMap.setField(BROWSER_VSID, "alertMessage", alert);
    }

    private void received(String text) {
        Map<String, Object> message;
        try {
            message = GSON.fromJson(text, MAP_TYPE.getType());
        } catch (RuntimeException malformed) {
            LOG.warn("A message from the host is no JSON object: {}", text);
            return;
        }
        if (message != null) {
            receive(message);
        }
    }

    @SuppressWarnings("unchecked")
    private void receive(Map<String, Object> message) {
        // the first message on the socket answers the hello: one that is no such answer (no key, another version, no
        // request id) comes from no host this client can talk to, and the socket goes
        if (helloSent && !helloAnswered && !"unsupported-protocol".equals(message.get("error"))
                && !answersHandshake(message)) {
            LOG.warn("An answer to the handshake was expected, not {}", message);
            var gone = socket;
            disconnected();
            gone.close(1000, "no handshake answer");
            return;
        }

        // the connection is back once the host answers past the handshake: a session it could not make closes the
        // socket after the handshake's answer, and the next attempt waits longer
        if (attempts > 0 && message.get("serverKey") == null) {
            attempts = 0;
        }

        if ("unsupported-protocol".equals(message.get("error"))) {
            LOG.warn("The host speaks protocol {}, this client {}", message.get("protocols"), PROTOCOL);
            stop(config.outdatedMessage());
            socket.close(1000, "outdated");
            dropSocket();
            return;
        }

        if (message.get("serverKey") instanceof String serverKey && keyPair != null) {
            try {
                key = new ChannelKey(ChannelCrypto.deriveKey(keyPair.getPrivate(),
                        ChannelCrypto.decodePublicKey(serverKey), id));
                storageDue = true;
            } catch (RuntimeException failed) {
                LOG.error("The handshake failed", failed);
            }
            keyPair = null;
        }

        // the first message on this socket answers the handshake: the requests that waited can go
        boolean answersHello = helloSent && !helloAnswered;
        if (answersHello) {
            helloAnswered = true;
            pageAnswered = true;
            down = false;
            // the page takes events again, and the attempt goes; its count stays until an answer past the handshake
            scopeMap.setField(BROWSER_VSID, "error", null);
            config.sessionStore()
                    .remove(RELOADED_KEY);
            startKeepAlive();
        }

        long requestId = message.get("requestId") instanceof Number n ? n.longValue() : -1;
        if (answersHello) {
            // the last request the host ran: the ones after it go again; one above every request this page made
            // (another page's, under this session id) numbers the next one after it
            lastSentRequestId = requestId;
            if (requestId >= requestCount) {
                requestCount = requestId + 1;
            }
        }
        if (requestId > lastProcessedId) {
            requests.headMap(requestId, true)
                    .clear();
            lastProcessedId = requestId;
        }

        if (message.get("fileRequests") instanceof List<?> requests && !requests.isEmpty()) {
            // the presenter waits for these, and its answer for it: they go now, also while the message is held
            var on = socket;
            int gen = generation;
            clientFiles.answer(requests, frame -> {
                synchronized (lock) {
                    if (gen != generation || socket != on) {
                        return false;
                    }
                    on.sendBinary(frame);
                    return true;
                }
            });
        }

        hold(message);

        flush();
    }

    // :: Requests

    void setFormField(String vsid, String name, Object value) {
        synchronized (lock) {
            setFormFieldLocked(vsid, name, value);
        }
    }

    /**
     * Holds what the user typed in a field of a form as the view's scope's value of it ({@code null} none): a value the
     * host writes back that differs from it is then a change. While the page is not connected none is kept, and none
     * for a view the client does not have.
     */
    void setScopeField(String vsid, String name, Object value) {
        synchronized (lock) {
            if (!down && scopeMap.get(vsid) != null) {
                scopeMap.setField(vsid, name, value);
            }
        }
    }

    /** Sets a form field for the next event; while the page is not connected, none is kept. */
    private void setFormFieldLocked(String vsid, String name, Object value) {
        if (down) {
            return;
        }
        formMap.computeIfAbsent(vsid, any -> new LinkedHashMap<>())
                .put(name, value);
    }

    /**
     * Queues the event {@code <vsid>:<code>} with what the user typed since the last one ({@code form} joins it) and
     * sends what the socket allows. Refused while the page is not connected (from a drop until a handshake is
     * answered): no request is made, and what was typed for it is dropped, so nothing the user did meanwhile runs
     * later. The page's own requests (its start, the keep-alive) are not refused.
     *
     * @return the request's id; {@code -1} when the page stopped or is not connected, and nothing goes out
     */
    long submit(String vsid, int code, Map<String, Object> form) {
        synchronized (lock) {
            return submitLocked(vsid, code, form);
        }
    }

    /**
     * Moves the history to {@code path} (the browser's event {@code -2}); its answer gives the entry it is at. Refused
     * while the page is not connected: the page stays at the host's address.
     */
    long navigate(String path) {
        synchronized (lock) {
            if (down) {
                return -1;
            }
            this.path = path;
            setFormFieldLocked(BROWSER_VSID, "p.path", path);
            long requestId = submitLocked(BROWSER_VSID, HISTORY, null);
            if (requestId >= 0) {
                historyRequestId = requestId;
            }
            return requestId;
        }
    }

    private long submitLocked(String vsid, int code, Map<String, Object> form) {
        if (outdated || closed) {
            // the alert's OK of a page that stopped: a new page
            if (outdated && !closed && BROWSER_VSID.equals(vsid) && code == ALERT_OK) {
                reload();
            }
            return -1;
        }
        if (down && !(BROWSER_VSID.equals(vsid) && (code == START || code == KEEP_ALIVE))) {
            clientFiles.forgetIn(formMap);
            formMap = new LinkedHashMap<>();
            return -1;
        }
        if (form != null && !form.isEmpty()) {
            formMap.computeIfAbsent(vsid, any -> new LinkedHashMap<>())
                    .putAll(form);
        }
        var request = new LinkedHashMap<String, Object>(formMap);
        formMap = new LinkedHashMap<>();
        request.put("event", List.of(vsid + ":" + code));
        long requestId = requestCount++;
        requests.put(requestId, request);
        flush();
        return requestId;
    }

    /** Sends, as one message, every request not sent yet; the first after the handshake goes even with none. */
    @SuppressWarnings("unchecked")
    private void flush() {
        if (socket == null || !helloAnswered || outdated) {
            return;
        }
        if (storageDue && lastSentRequestId + 1 >= requestCount) {
            submitLocked(BROWSER_VSID, KEEP_ALIVE, null);
            return;
        }
        var unsent = requests.tailMap(lastSentRequestId, false);
        if (unsent.isEmpty()) {
            return;
        }
        var message = new LinkedHashMap<String, Object>();
        var events = new ArrayList<String>();
        message.put("requestId", 0L);
        message.put("event", events);
        for (var entry : unsent.entrySet()) {
            for (var field : entry.getValue()
                    .entrySet()) {
                if ("event".equals(field.getKey())) {
                    events.addAll((List<String>) field.getValue());
                } else {
                    var form = (Map<String, Object>) message.computeIfAbsent(field.getKey(),
                            any -> new LinkedHashMap<String, Object>());
                    ((Map<String, Object>) field.getValue()).forEach((name, value) -> form.put(name,
                            value instanceof SecretValue secret ? key.encipher(secret.text()) : value));
                }
            }
            message.put("requestId", entry.getKey());
            lastSentRequestId = entry.getKey();
        }
        if (storageDue) {
            storageDue = false;
            localeSent = null;
            var storage = storageForTheHost();
            if (!storage.isEmpty()) {
                message.put("storage", storage);
            }
        }
        addLocale(message);
        send(message);
    }

    /**
     * Tells the host the page's language and time zone in the first message after the handshake, and again when either
     * changed since; values the page does not know are left out, and so is the field.
     */
    private void addLocale(Map<String, Object> message) {
        ClientLocale told;
        try {
            told = config.locale()
                    .get();
        } catch (RuntimeException e) {
            LOG.warn("The page's language and time zone could not be read", e);
            told = null;
        }
        if (told == null) {
            told = ClientLocale.UNKNOWN;
        }
        if (told.equals(localeSent)) {
            return;
        }
        localeSent = told;
        var locale = new LinkedHashMap<String, Object>();
        if (told.language() != null) {
            locale.put("language", told.language());
        }
        if (told.timeZone() != null) {
            locale.put("timeZone", told.timeZone());
        }
        if (!locale.isEmpty()) {
            message.put("locale", locale);
        }
    }

    private void send(Map<String, Object> message) {
        var json = GSON.toJson(message);
        LOG.debug("→ {}", json);
        socket.send(json);
    }

    private void startKeepAlive() {
        cancel(keepAlive);
        long interval = KEEP_ALIVE_INTERVAL.toMillis();
        keepAlive = timer.scheduleAtFixedRate(() -> {
            synchronized (lock) {
                if (socket != null && helloAnswered && !outdated) {
                    submitLocked(BROWSER_VSID, KEEP_ALIVE, null);
                }
            }
        }, interval, interval, TimeUnit.MILLISECONDS);
    }

    // :: Storage

    /** Whether a key of a scope is not the application's: the bridge's own in the tab, a secure view's at rest. */
    private static boolean reserved(String scope, String key) {
        return (!PERSISTENT_SECURE.equals(scope) && key.startsWith(SECURE_PREFIX))
                || (SESSION.equals(scope) && (SESSION_ID_KEY.equals(key) || RELOADED_KEY.equals(key)));
    }

    /** The page's store of a scope of the protocol's {@code storage}; {@code null} for one it does not have. */
    private ClientStorage storeOf(String scope) {
        return switch (scope) {
            case SESSION -> config.sessionStore();
            case PERSISTENT -> config.persistentStore();
            case PERSISTENT_SECURE -> {
                var secure = config.persistentStore()
                        .secure();
                yield secure != config.persistentStore() ? secure : null;
            }
            default -> null;
        };
    }

    /** What the page keeps, by scope, ciphered with the socket's key; a scope with nothing kept is left out. */
    private Map<String, Object> storageForTheHost() {
        var result = new LinkedHashMap<String, Object>();
        for (var scope : List.of(SESSION, PERSISTENT, PERSISTENT_SECURE)) {
            var store = storeOf(scope);
            if (store == null) {
                continue;
            }
            var ciphered = new LinkedHashMap<String, String>();
            store.all()
                    .forEach((k, v) -> {
                        if (!reserved(scope, k) && v != null) {
                            ciphered.put(k, key.encipher(v));
                        }
                    });
            if (!ciphered.isEmpty()) {
                result.put(scope, ciphered);
            }
        }
        return result;
    }

    /** Keeps what the host changed, in order: a value is kept, {@code null} removes the key, one that does not decipher is refused. */
    private void keep(Map<String, Object> delta) {
        for (var scope : List.of(SESSION, PERSISTENT, PERSISTENT_SECURE)) {
            var store = storeOf(scope);
            if (store == null || !(delta.get(scope) instanceof Map<?, ?> entries)) {
                continue;
            }
            for (var entry : entries.entrySet()) {
                var name = String.valueOf(entry.getKey());
                if (reserved(scope, name)) {
                    LOG.warn("The host kept a reserved key: {}", name);
                } else if (entry.getValue() instanceof String ciphered && !ciphered.isEmpty()) {
                    try {
                        store.set(name, key.decipher(ciphered));
                    } catch (RuntimeException undecipherable) {
                        LOG.warn("A value the host kept did not decipher: {}", name);
                    }
                } else {
                    store.remove(name);
                }
            }
        }
    }

    // :: Hold and draw

    private void hold(Map<String, Object> message) {
        boolean pending = Boolean.TRUE.equals(message.get("pending"));
        if (held != null) {
            held.add(message);
            if (!pending) {
                drawHeld();
            }
            return;
        }
        if (pending && message.get("uri") != null) {
            held = new ArrayList<>();
            held.add(message);
            holdTimer = timer.schedule(() -> {
                synchronized (lock) {
                    drawHeld();
                }
            }, HOLD_LIMIT.toMillis(), TimeUnit.MILLISECONDS);
            return;
        }
        draw(message);
    }

    private void drawHeld() {
        var waiting = held;
        if (waiting == null) {
            return;
        }
        held = null;
        cancel(holdTimer);
        waiting.forEach(this::draw);
    }

    private void dropHeld() {
        held = null;
        cancel(holdTimer);
    }

    @SuppressWarnings("unchecked")
    private void draw(Map<String, Object> message) {
        Long requestId = message.get("requestId") instanceof Number n ? n.longValue() : null;
        var msgUri = message.get("uri") instanceof String s ? s : null;
        // while a Back or Forward waits for its answer, the client is at the entry it went to: an address from
        // before that answer (the one a handshake's answer brings) changes nothing
        if (msgUri != null && (historyRequestId == null || (requestId != null && requestId >= historyRequestId))) {
            path = msgUri;
            uri = msgUri;
            historyRequestId = null;
        }

        List<ScopeSnapshot> snapshots = Collections.emptyList();
        if (message.get("scopes") instanceof List<?> scopes && !scopes.isEmpty()) {
            snapshots = scopeMap.applyScopes((List<Object>) scopes);
        }

        // after the scopes that let go of them
        List<String> released = Collections.emptyList();
        if (message.get("releasedViews") instanceof List<?> list) {
            released = new ArrayList<>();
            for (Object vsid : list) {
                released.add(String.valueOf(vsid));
            }
            scopeMap.applyReleased(released);
        }
        // the views the host still has, after a reconnection or in the answer that starts a session made again: any
        // other was released while the socket was down, or belonged to the session before
        if (message.get("activeViews") instanceof List<?> list) {
            var alive = new ArrayList<String>();
            for (Object vsid : list) {
                alive.add(String.valueOf(vsid));
            }
            scopeMap.applyActive(alive, BROWSER_VSID);
        }

        // what the host changed in the page's storage: kept when its message is drawn, after its scopes (a message held
        // for its loads, when the hold is released)
        var storage = message.get("storage") instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
        if (storage != null) {
            keep(storage);
        }
        inbound.add(new HostResponse(requestId, msgUri, snapshots, released, storage));
    }

    // :: Reading

    ScopeMap scopes() {
        return scopeMap;
    }

    /** The key of the current socket; {@code null} before its handshake is answered. */
    ChannelKey channelKey() {
        return key;
    }

    String uri() {
        return uri;
    }

    long startRequestId() {
        synchronized (lock) {
            return startRequestId;
        }
    }

    boolean isOutdated() {
        return outdated;
    }

    boolean isClosed() {
        return closed;
    }

    ClientStorage sessionStore() {
        return config.sessionStore();
    }

    ClientStorage persistentStore() {
        return config.persistentStore();
    }

    /** The messages read from the sockets, handled. */
    long messagesRead() {
        return messagesRead.get();
    }

    /** The next message drawn, or {@code null} when none comes within {@code timeout} or the client is closed. */
    HostResponse receive(Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (true) {
            var response = inbound.poll(Math.min(100, Math.max(0, deadline - System.currentTimeMillis())),
                    TimeUnit.MILLISECONDS);
            if (response != null) {
                return response;
            }
            if (closed || System.currentTimeMillis() >= deadline) {
                return null;
            }
        }
    }

    /**
     * The first message drawn that answers {@code requestId} — its {@code requestId} is that one or a later one —,
     * skipping the others; {@code null} when none comes within {@code timeout}.
     */
    HostResponse receiveFor(long requestId, Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                return null;
            }
            var response = receive(Duration.ofMillis(remaining));
            if (response == null) {
                return null;
            }
            if (response.requestId() != null && response.requestId() >= requestId) {
                return response;
            }
            LOG.debug("Skipping a message that answers request {}", response.requestId());
        }
    }

    private static void cancel(ScheduledFuture<?> task) {
        if (task != null) {
            task.cancel(false);
        }
    }

    /** Hears one socket: what an older one tells is not heard, and its end is heard once. */
    private final class SocketListener implements Transport.Listener {

        private final int gen;

        SocketListener(int gen) {
            this.gen = gen;
        }

        @Override
        public void onOpen() {
            synchronized (lock) {
                if (gen == generation && socket != null) {
                    opened();
                }
            }
        }

        @Override
        public void onText(String text) {
            LOG.debug("← {}", text);
            synchronized (lock) {
                if (gen == generation && socket != null) {
                    received(text);
                }
            }
            messagesRead.incrementAndGet();
        }

        @Override
        public void onClose(int code) {
            LOG.debug("Socket closed: {}", code);
            synchronized (lock) {
                if (gen == generation && socket != null) {
                    closed(code);
                }
            }
        }

        @Override
        public void onError(Throwable error) {
            LOG.debug("Socket failed: {}", error.toString());
            synchronized (lock) {
                if (gen == generation && socket != null) {
                    disconnected();
                }
            }
        }
    }
}
