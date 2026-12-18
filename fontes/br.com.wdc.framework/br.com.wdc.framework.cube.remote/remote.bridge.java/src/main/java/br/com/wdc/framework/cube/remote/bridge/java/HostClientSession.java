package br.com.wdc.framework.cube.remote.bridge.java;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;

import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeMap;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeSnapshot;

/**
 * Low-level WebSocket session for the Host/Shell protocol.
 * <p>
 * Manages the WebSocket connection, message framing, JSON parsing, and an
 * inbound queue. Consumers call {@link #receive(Duration)} to block until
 * the next server message arrives.
 * <p>
 * While connected, it sends the keep-alive ({@code {"ping":true}}) every {@link #PING_INTERVAL}: the server extends
 * the session's life and answers with the views it released ({@code releasedViews}), which arrive in the inbound
 * queue as a message with no request id.
 * <p>
 * A navigation's message that says more is coming ({@code uri} with {@code "pending": true}, protocol §9.3) is held,
 * with every message after it, until one comes without {@code "pending": true} or {@link #HOLD_LIMIT} passes; then they
 * are applied in order, at once: the scopes, the address and the released views of each, and each goes to the inbound
 * queue. A held answer reaches {@link #receiveFor} at the latest {@link #HOLD_LIMIT} after it arrived.
 */
final class HostClientSession implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(HostClientSession.class);

    static final String BROWSER_VSID = "7b32e816a191:0";

    /** How often the keep-alive goes to the server. */
    static final Duration PING_INTERVAL = Duration.ofSeconds(15);

    /** The longest a navigation's message is held while the loads it started are pending. */
    static final Duration HOLD_LIMIT = Duration.ofMillis(1000);

    private static final String PING = "{\"ping\":true}";

    private static final Gson GSON = new GsonBuilder()
            .serializeNulls()
            .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE)
            .create();

    private static final TypeToken<Map<String, Object>> MAP_TYPE = new TypeToken<>() {};

    private final HttpClient http;
    private WebSocket ws;
    private final LinkedBlockingQueue<HostResponse> inbound = new LinkedBlockingQueue<>();
    /** The host's answer to the handshake: the first message of the connection. */
    private final CompletableFuture<Map<String, Object>> handshake = new CompletableFuture<>();
    private final ScopeMap scopeMap;

    /** The last address the host sent ({@code uri}), signed: where its history is. */
    private volatile String uri;
    private volatile boolean closed = false;
    /** Runs the keep-alive and the end of a hold. */
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        var t = new Thread(r, "host-client-timer");
        t.setDaemon(true);
        return t;
    });

    /** Guards {@link #held} and {@link #holdNumber}. */
    private final Object holdLock = new Object();
    /** The messages held since a navigation said more is coming, in the order received; empty when none is. */
    private final List<Map<String, Object>> held = new ArrayList<>();
    /** Counts the holds: the end of a hold's time lets go only of that hold. */
    private long holdNumber;
    /** The messages read from the connection after the handshake, held ones included. */
    private final AtomicLong messagesRead = new AtomicLong();

    HostClientSession(ScopeMap scopeMap) {
        this.http = HttpClient.newHttpClient();
        this.scopeMap = scopeMap;
    }

    void connect(String wsUrl) {
        LOG.debug("Connecting to {}", wsUrl);
        this.ws = http.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(URI.create(wsUrl), new MessageListener())
                .join();
        LOG.debug("WebSocket connected");
    }

    /**
     * Sends the handshake and waits for the host's answer, the connection's first message.
     *
     * @return the answer: {@code {"protocol", "serverKey"}}, or {@code {"error": "unsupported-protocol", ...}}
     */
    Map<String, Object> handshake(String message, Duration timeout) throws InterruptedException, TimeoutException {
        send(message);
        try {
            return handshake.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException closed) {
            throw new IllegalStateException("The connection closed during the handshake", closed.getCause());
        }
    }

    /** Starts the keep-alive, once the handshake is done (a ping is not a handshake). */
    void startPinging() {
        long interval = PING_INTERVAL.toMillis();
        timer.scheduleAtFixedRate(this::ping, interval, interval, TimeUnit.MILLISECONDS);
    }

    /** One message at a time: the WebSocket takes a new one only after the previous was sent. */
    synchronized void send(String json) {
        LOG.debug("→ {}", json);
        ws.sendText(json, true).join();
    }

    private void ping() {
        if (closed) {
            return;
        }
        try {
            send(PING);
        } catch (Exception caught) {
            LOG.debug("Keep-alive not sent: {}", caught.getMessage());
        }
    }

    /**
     * Blocks until the next server message is available or the timeout elapses.
     *
     * @return the parsed response, or {@code null} on timeout
     */
    HostResponse receive(Duration timeout) throws InterruptedException {
        return inbound.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Blocks until a server message with the given {@code requestId} arrives, or the timeout elapses.
     * Intermediate messages (no requestId or different requestId) are discarded — their scopes are
     * already applied to the shared {@link ScopeMap} by the WebSocket listener.
     *
     * @return the matching response, or {@code null} on timeout
     */
    HostResponse receiveFor(long requestId, Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return null;
            HostResponse r = inbound.poll(remaining, TimeUnit.MILLISECONDS);
            if (r == null) return null;
            if (r.requestId() != null && r.requestId() == requestId) return r;
            LOG.debug("Skipping intermediate message (requestId={})", r.requestId());
        }
    }

    boolean isClosed() {
        return closed;
    }

    /** The messages read from the connection after the handshake, held ones included. */
    long messagesRead() {
        return messagesRead.get();
    }

    @Override
    public void close() {
        closed = true;
        releaseHeld();
        timer.shutdownNow();
        if (ws != null) {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        }
        http.close();
    }

    /** The last address the host sent, signed; {@code null} before the first. */
    String uri() {
        return uri;
    }

    // :: Hold of a pending navigation (protocol §9.3)

    /**
     * Applies a message from the host, or holds it: a navigation's message that says more is coming starts a hold,
     * and while one lasts each message joins it, until one says nothing more is.
     */
    private void deliver(Map<String, Object> msg) {
        synchronized (holdLock) {
            boolean pending = Boolean.TRUE.equals(msg.get("pending"));
            if (!held.isEmpty()) {
                held.add(msg);
                if (!pending) {
                    releaseHeldLocked();
                }
            } else if (pending && msg.get("uri") != null && !closed) {
                held.add(msg);
                long hold = ++holdNumber;
                timer.schedule(() -> endOfHold(hold), HOLD_LIMIT.toMillis(), TimeUnit.MILLISECONDS);
            } else {
                inbound.add(apply(msg));
            }
        }
        messagesRead.incrementAndGet();
    }

    /** The hold's time is over: what it held is applied, if that hold is still the one going on. */
    private void endOfHold(long hold) {
        synchronized (holdLock) {
            if (hold == holdNumber) {
                releaseHeldLocked();
            }
        }
    }

    /**
     * Applies what is held, in order. When the connection ends, the messages it delivered are applied: they arrived
     * whole, and an answer among them may be awaited.
     */
    private void releaseHeld() {
        synchronized (holdLock) {
            releaseHeldLocked();
        }
    }

    private void releaseHeldLocked() {
        holdNumber++;
        for (var msg : held) {
            inbound.add(apply(msg));
        }
        held.clear();
    }

    /** Applies a message to the shared scopes and the address, and parses it. */
    @SuppressWarnings("unchecked")
    private HostResponse apply(Map<String, Object> msg) {
        Long requestId = null;
        Object rid = msg.get("requestId");
        if (rid instanceof Number n) requestId = n.longValue();

        String msgUri = (String) msg.get("uri");
        if (msgUri != null) {
            this.uri = msgUri;
        }

        // Parse storage delta (if present)
        Map<String, Object> storageDelta = null;
        Object rawStorage = msg.get("storage");
        if (rawStorage instanceof Map<?, ?> storageMap) {
            storageDelta = (Map<String, Object>) storageMap;
        }

        // Parse scopes
        List<ScopeSnapshot> snapshots = Collections.emptyList();
        Object rawScopes = msg.get("scopes");
        if (rawScopes instanceof List<?> scopeList && !scopeList.isEmpty()) {
            // Applied to the shared map first: a patch is answered with the scope as it is after it
            snapshots = scopeMap.applyScopes((List<Object>) scopeList);
        }

        // Parse released views
        List<String> released = Collections.emptyList();
        Object rawReleased = msg.get("releasedViews");
        if (rawReleased instanceof List<?> relList) {
            released = new ArrayList<>();
            for (Object r : relList) {
                released.add(String.valueOf(r));
            }
            scopeMap.applyReleased(released);
        }

        return new HostResponse(requestId, msgUri, snapshots, released, storageDelta);
    }

    // :: WebSocket Listener

    private final class MessageListener implements WebSocket.Listener {

        private final StringBuilder buf = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            buf.append(data);
            if (last) {
                String text = buf.toString();
                buf.setLength(0);
                try {
                    if (!handshake.isDone()) {
                        LOG.debug("← {}", text);
                        handshake.complete(GSON.fromJson(text, MAP_TYPE.getType()));
                    } else {
                        LOG.debug("← {}", text);
                        deliver(GSON.fromJson(text, MAP_TYPE.getType()));
                    }
                } catch (Exception e) {
                    LOG.warn("Failed to parse server message: {}", text, e);
                }
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            LOG.debug("WebSocket closed: {} {}", statusCode, reason);
            closed = true;
            handshake.completeExceptionally(new IllegalStateException("closed: " + statusCode + " " + reason));
            releaseHeld();
            timer.shutdownNow();
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            LOG.warn("WebSocket error", error);
            closed = true;
            handshake.completeExceptionally(error);
            releaseHeld();
            timer.shutdownNow();
        }
    }
}
