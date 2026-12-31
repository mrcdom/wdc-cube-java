package br.com.wdc.store.view.remote.shell.cn1.bridge;

import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.Timer;
import java.util.TimerTask;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.io.Preferences;
import com.codename1.io.WebSocket;
import com.codename1.io.WebSocketState;
import com.codename1.l10n.L10NManager;
import com.codename1.ui.CN;

/**
 * Bridge protocol client (Codename One side) — connection, scopes and event submission.
 *
 * <p>
 * The presenters run on the server (remote.host); here we only keep the map of received scopes
 * (vsid -> fields) and re-render the current screen on each push.
 * </p>
 *
 * <p>
 * Threads: the WebSocket's callbacks and the timers run on background threads; what the shell reads (the scope map,
 * the client storage, the saved address) and the queue of requests change only on the EDT. A server message is
 * parsed where it arrives, then applied and handed to the shell ({@link Listener#onPush}) in one EDT task.
 * </p>
 *
 * <p>
 * The wire is the remote protocol, version {@value #PROTOCOL} ({@code conformance/README.md} of the remote
 * framework). The page's requests are numbered from {@code 0} and wait in a {@link RequestQueue} until the host says
 * it ran them. Each connection starts with the handshake ({@link Cn1Crypto}): {@code {"requestId": <last answered>,
 * "newPage", "path", "clientKey", "appId", "protocol": 3}} — the whole session id, which proves the session, while the
 * socket's path carries only its route, which opens nothing —, and nothing else goes out until the host answers with
 * its {@code serverKey}; both ends then hold the connection's AES-256 key, which ciphers the storage values and
 * sensitive parameters (e.g. the password). Right after the answer the first message goes, with the client storage:
 * the requests from the first one the host did not run — the page's start (event {@code -1} of the browser, with the
 * saved address) the first time —, or the keep-alive (event {@code 2} of the browser) when none waits. A host that
 * refuses the version ({@code unsupported-protocol}, close {@value #CLOSE_UNSUPPORTED_PROTOCOL}) leaves the session
 * out of date: nothing more is sent and the shell is told ({@code onOutdated}).
 * </p>
 *
 * <p>
 * A connection that drops is opened again, after {@code min(2000·n, 120000)} ms for the n-th attempt in a row, on
 * the same session; the count starts again once the host answers past a handshake. A close
 * {@value #CLOSE_SESSION_INVALID} (the session is gone) starts a new page: a new session id, and the shell drops the
 * views of the old one ({@link ConnectionListener}); refused again before the host answered a handshake, the session
 * is out of date instead.
 * </p>
 *
 * <p>
 * Once the handshake is answered, the keep-alive goes every {@link #KEEP_ALIVE_INTERVAL_MS}: the server extends the
 * session's life and answers with the views it released ({@code releasedViews}), which the shell reconciles with the
 * views it has mounted.
 * </p>
 *
 * <p>
 * A navigation whose loads are still pending is held ({@link NavigationHold}): its message and those after it are
 * applied together, in one EDT task, once the last load is answered or a second passed — the user sees the screen
 * they were on, then the new one with its data. When the connection drops, what is held is applied (it arrived whole);
 * when the session stops for good, it is dropped.
 * </p>
 */
public final class BridgeSession {

    /** BrowserPresenter's vsid (root of the navigation tree). */
    public static final String BROWSER_VSID = "7b32e816a191:0";

    /** The browser's codes: the page's start, the keep-alive. */
    private static final int START = -1;
    private static final int KEEP_ALIVE = 2;

    /** Preference (client-only) with the last navigated path, to restore the screen on reopening. */
    private static final String INTENT_PREF = "wdc.lastIntent";

    /** How often the keep-alive goes to the server. */
    private static final long KEEP_ALIVE_INTERVAL_MS = 15000L;

    /** Connection and response timeout of {@code /api/session/init}. */
    private static final int SESSION_INIT_TIMEOUT_MS = 10000;

    /** The version of the remote protocol this client speaks. */
    public static final int PROTOCOL = 3;

    /** The key that marks a scope sent as a patch. */
    static final String PATCH = "~";

    /** Close code of a host that does not speak {@link #PROTOCOL}. */
    public static final int CLOSE_UNSUPPORTED_PROTOCOL = 4002;

    /** Close code of a session id the host does not accept (forged, or the session is gone). */
    public static final int CLOSE_SESSION_INVALID = 4001;

    /**
     * Close code of a session another client took over: this one stops, as when out of date, and does not reconnect,
     * which would take the session back.
     */
    public static final int CLOSE_SESSION_REPLACED = 4004;

    /** What the shell is told about the connection, on the EDT. */
    public interface ConnectionListener {
        /** The connection dropped; the next attempt is in {@code delayMs}. */
        void onDisconnected(int attempt, long delayMs);

        /** The host no longer has the session: a new one starts, and the views of the old one are gone. */
        void onSessionReplaced();
    }

    /**
     * Push notification — on the EDT, with the vsids of the views <b>received</b> (dirty on the server),
     * <b>released</b> in this push, and the server's snapshot of every <b>active</b> view ({@code null} when the
     * message has none). The scopes of the released views and of those out of the snapshot are still in the map: the
     * shell drops ({@link #forget}) those it does not have mounted. Each push passes its own lists (no shared state),
     * so bursts of pushes do not overwrite each other.
     */
    public interface Listener {
        void onPush(List<String> received, List<String> released, List<String> active);
    }

    private final String base;     // e.g.: http://localhost:8080
    private final String wsBase;   // e.g.: ws://localhost:8080
    private final Listener listener;
    /**
     * Runs on the EDT, once, when the session stops for good: the host refused this client's protocol version, or
     * another client took the session over ({@link #isReplaced}).
     */
    private final Runnable onOutdated;
    private final ConnectionListener connectionListener;
    /** Consecutive failed attempts; back to 0 when the host answers past a handshake. */
    private int attempts;
    private Timer retry;

    private final Map<String, Map<String, Object>> scopes = new HashMap<>();
    private final Cn1ClientStorage clientStorage = new Cn1ClientStorage();
    /** The files the user chose, until the host reads them. */
    private final Cn1ClientFiles clientFiles = new Cn1ClientFiles();
    /** The page's requests (EDT). */
    private final RequestQueue queue = new RequestQueue();

    /** The form data kept for the next event, by view ({@link #keep}). */
    private final Map<String, Map<String, Object>> kept = new HashMap<String, Map<String, Object>>();
    /** The current connection; {@code null} between a drop and the next attempt. */
    private volatile WebSocket ws;
    private volatile String appId;
    /** This connection's key agreement, until the host answers it (EDT). */
    private Cn1Crypto.Handshake handshake;
    /** The connection key; {@code null} until the handshake is answered (EDT). */
    private Cn1Crypto crypto;
    /** Whether the handshake went out on the current connection, and whether the host answered it (EDT). */
    private boolean helloSent;
    private boolean helloAnswered;
    /**
     * Whether the page is not connected (EDT): from the moment its connection drops until a handshake is answered.
     * Meanwhile the page takes no event of its views: nothing the user did then runs later. A page that never connected
     * yet is not down: its start waits for the first connection.
     */
    private boolean down;
    /** Whether the next message goes with the client storage: the first after an answered handshake (EDT). */
    private boolean storageDue;
    /** The language and time zone the last message told on this connection, as {@code language|timeZone}. */
    private String localeSent;
    /** Whether the page started again for a refused session (4001) and no handshake was answered since. */
    private boolean reloadedForSession;
    private volatile boolean outdated;
    private volatile boolean replaced;
    private String uri = "";
    private Timer pinger;
    /** A navigation held while its loads are pending (EDT): each message with the key that deciphers its storage. */
    private final NavigationHold<Received> hold = new NavigationHold<>(BridgeSession::scheduleOnEdt,
            received -> applyMessage(received.message, received.key));

    /** A server message as it arrived: parsed, with the key of the connection it came on. */
    private static final class Received {
        final Map<String, Object> message;
        final Cn1Crypto key;

        Received(Map<String, Object> message, Cn1Crypto key) {
            this.message = message;
            this.key = key;
        }
    }

    public BridgeSession(String base, Listener listener, Runnable onOutdated, ConnectionListener connectionListener) {
        this.base = base;
        this.wsBase = "ws" + base.substring(4); // http:// -> ws:// (local environment)
        this.listener = listener;
        this.onOutdated = onOutdated;
        this.connectionListener = connectionListener;
    }

    /** Blocking (call off the EDT): performs session/init, queues the page's start and opens the WebSocket. */
    public void connect() {
        appId = newSessionId();
        CN.callSeriallyAndWait(this::queueStart);
        openSocket();
    }

    /**
     * The page's start (event {@code -1} of the browser), at the saved address — the last screen — or the start; it
     * goes once the host answers the handshake (EDT).
     */
    private void queueStart() {
        String savedPath = Preferences.get(INTENT_PREF, "");
        uri = savedPath != null && !savedPath.isEmpty() ? savedPath : "/";
        Map<String, Object> browserForm = new HashMap<>();
        browserForm.put("p.path", uri);
        queue.add(BROWSER_VSID, START, browserForm);
    }

    /** Asks the host for a new session id ({@code GET /api/session/init}); blocking. */
    private String newSessionId() {
        ConnectionRequest req = new ConnectionRequest();
        req.setUrl(base + "/api/session/init");
        req.setPost(false);
        // A failure goes to the caller (the splash with its retry, or the reconnection's backoff), not to CN1's dialog
        req.setFailSilently(true);
        req.setReadResponseForErrors(true);
        req.setTimeout(SESSION_INIT_TIMEOUT_MS);
        req.setReadTimeout(SESSION_INIT_TIMEOUT_MS);
        NetworkManager.getInstance().addToQueueAndWait(req);

        byte[] data = req.getResponseData();
        if (req.getResponseCode() != 200 || data == null) {
            throw new RuntimeException("session/init failed (HTTP " + req.getResponseCode() + ")");
        }
        Map<String, Object> init = parse(new String(data));
        String id = str(init.get("appId"));
        if (id == null) {
            throw new RuntimeException("session/init without appId");
        }
        return id;
    }

    /** Opens a connection on the current session id; its handshake comes first. */
    private void openSocket() {
        WebSocket socket = WebSocket.build(wsBase + "/dispatcher/" + routeOf(appId))
                .onConnect(w -> CN.callSerially(() -> sendHandshake(w)))
                .onTextMessage((w, msg) -> {
                    if (w != ws) {
                        return; // a connection a newer one replaced
                    }
                    final Map<String, Object> resp;
                    try {
                        resp = parse(msg);
                    } catch (RuntimeException malformed) {
                        return; // malformed message — ignored; the previous scopes remain
                    }
                    CN.callSerially(() -> receive(w, resp));
                })
                .onClose((w, code, reason) -> CN.callSerially(() -> closed(w, code)))
                .onError((w, ex) -> CN.callSerially(() -> {
                    if (w == ws) {
                        stopPinging();
                        scheduleReconnect(false);
                    }
                }));
        ws = socket; // before connecting: the callbacks only listen to the current connection
        socket.connect();
    }

    /** The connection closed (EDT). */
    private void closed(WebSocket w, int code) {
        if (w != ws) {
            return;
        }
        stopPinging();
        if (code == CLOSE_UNSUPPORTED_PROTOCOL) {
            markOutdated();
        } else if (code == CLOSE_SESSION_REPLACED) {
            replaced = true;
            markOutdated();
        } else if (code == CLOSE_SESSION_INVALID && reloadedForSession) {
            // refused again before the host answered a handshake: out of date, instead of starting over forever
            markOutdated();
        } else if (code == CLOSE_SESSION_INVALID) {
            reloadedForSession = true;
            scheduleReconnect(true);
        } else {
            scheduleReconnect(false);
        }
    }

    /**
     * After a dropped connection (EDT): waits {@code min(2000·n, 120000)} ms and opens another, with a new page on a
     * new session id first when the host no longer has this one. Once per dropped connection.
     */
    private synchronized void scheduleReconnect(final boolean newSession) {
        if (outdated || retry != null) {
            return;
        }
        ws = null; // first: from here on, what is submitted waits for the next connection
        down = true;
        crypto = null;
        handshake = null;
        helloSent = false;
        helloAnswered = false;
        storageDue = false;
        attempts++;
        final int attempt = attempts;
        final long delay = Math.min(2000L * attempt, 120000L);
        hold.release(); // after the messages already on their way to the EDT
        connectionListener.onDisconnected(attempt, delay);
        retry = new Timer();
        retry.schedule(new TimerTask() {
            @Override
            public void run() {
                synchronized (BridgeSession.this) {
                    retry = null;
                }
                try {
                    if (newSession) {
                        appId = newSessionId();
                        // The old session's scopes go before the new connection opens, so none of its pushes is wiped;
                        // the page starts again, its requests counted from the start
                        CN.callSeriallyAndWait(() -> {
                            scopes.clear();
                            queue.reset();
                            queueStart();
                            connectionListener.onSessionReplaced();
                        });
                    }
                    openSocket();
                } catch (RuntimeException failed) {
                    CN.callSerially(() -> scheduleReconnect(newSession));
                }
            }
        }, delay);
    }

    /** The first message of the connection (EDT): the last request answered, the version and an ephemeral key. */
    private void sendHandshake(WebSocket w) {
        if (w != ws || outdated) {
            return;
        }
        stopPinging();
        crypto = null;
        helloAnswered = false;
        storageDue = false;
        handshake = Cn1Crypto.newHandshake();
        if (trySend(w, JSONParser.mapToJson(queue.hello(appId, uri, handshake.clientKey(), PROTOCOL)))) {
            helloSent = true;
        }
    }

    /**
     * A server message (EDT): the answer to the handshake brings the host's key, from which the connection key is
     * derived, and the last request the host ran; each message drops the requests it answers, and is applied — or
     * held with a pending navigation —; then what waits goes out. A refusal of the version leaves the session out of
     * date.
     */
    private void receive(WebSocket w, Map<String, Object> resp) {
        if (w != ws || outdated) {
            return;
        }
        Object serverKey = resp.get("serverKey");
        // the first message on the socket answers the hello: one that is no such answer (no key, another version, no
        // request id) comes from no host this client can talk to, and the connection goes
        if (helloSent && !helloAnswered && !"unsupported-protocol".equals(str(resp.get("error")))
                && !answersHandshake(resp)) {
            scheduleReconnect(false);
            w.close();
            return;
        }
        // the connection is back once the host answers past the handshake: a session it could not make closes the
        // connection after the handshake's answer (1011), and the next attempt waits longer
        if (attempts > 0 && serverKey == null) {
            attempts = 0;
        }
        if ("unsupported-protocol".equals(str(resp.get("error")))) {
            markOutdated();
            w.close();
            return;
        }
        if (serverKey instanceof String && handshake != null) {
            try {
                crypto = handshake.agree((String) serverKey, appId);
                storageDue = true;
            } catch (Exception e) {
                w.close();
                return;
            } finally {
                handshake = null;
            }
        }
        long requestId = resp.get("requestId") instanceof Number ? ((Number) resp.get("requestId")).longValue() : -1;
        if (helloSent && !helloAnswered) {
            helloAnswered = true;
            down = false;
            reloadedForSession = false;
            queue.handshakeAnswered(requestId);
            startPinging();
        } else {
            queue.answered(requestId);
        }
        // the host's requests for files are answered at once, also while the message that asks is held
        Object fileRequests = resp.get("fileRequests");
        if (fileRequests instanceof List) {
            clientFiles.answer((List<?>) fileRequests, frame -> trySendBinary(w, frame));
        }
        hold.offer(new Received(resp, crypto), NavigationHold.isPending(resp), NavigationHold.isNavigation(resp));
        flush(w);
    }

    /**
     * Keeps the files the user chose ({@link Cn1ClientFiles.Chosen}) until the host reads them, and gives what an
     * event's form data carries of each: its id, name, size and type. None while the page is not connected: no event
     * of it goes then, nor the files it would send.
     */
    public List<Map<String, Object>> chooseFiles(List<?> files) {
        if (down) {
            return new ArrayList<Map<String, Object>>();
        }
        return clientFiles.choose(files);
    }

    /**
     * The address a download's value names ({@code {"name", "type", "url"}}), under this session; {@code null} for no
     * value.
     */
    public String downloadUrl(Map<String, Object> download) {
        String url = download != null ? str(download.get("url")) : null;
        return url == null || appId == null ? null : base + "/dispatcher/" + routeOf(appId) + "/" + url;
    }

    /** The route of a session id: its part before the dot, which a socket's path and a download's address carry. */
    static String routeOf(String sessionId) {
        int dot = sessionId.indexOf('.');
        return dot < 0 ? sessionId : sessionId.substring(0, dot);
    }

    /** Whether a message answers the hello: the host's key, this client's version and the last request it ran. */
    static boolean answersHandshake(Map<String, Object> resp) {
        Object serverKey = resp.get("serverKey");
        Object version = resp.get("protocol");
        return serverKey instanceof String && ((String) serverKey).length() > 0 && version instanceof Number
                && ((Number) version).intValue() == PROTOCOL && resp.get("requestId") instanceof Number;
    }

    /** Sends what waits (EDT): the first message after the handshake goes even with nothing queued. */
    private void flush(WebSocket w) {
        if (w == null || w != ws || !helloAnswered || outdated || crypto == null) {
            return;
        }
        if (storageDue && !queue.hasUnsent()) {
            queue.add(BROWSER_VSID, KEEP_ALIVE, null);
        }
        Map<String, Object> msg = queue.next();
        if (msg == null) {
            return;
        }
        if (storageDue) {
            storageDue = false;
            localeSent = null;
            Map<String, Object> storage = clientStorage.bootstrap(crypto);
            if (!storage.isEmpty()) {
                msg.put("storage", storage);
            }
        }
        addLocale(msg);
        // a message that does not go out stays in the queue: the next handshake's answer sends it again
        trySend(w, msg, crypto);
    }

    /**
     * Tells the host the device's language and time zone in the first message after the handshake, and again when
     * either changed since; a value the device does not give is left out, and so is the field.
     */
    private void addLocale(Map<String, Object> msg) {
        String language = deviceLanguage();
        String timeZone = deviceTimeZone();
        String key = (language == null ? "" : language) + "|" + (timeZone == null ? "" : timeZone);
        if (key.equals(localeSent)) {
            return;
        }
        localeSent = key;
        if (language == null && timeZone == null) {
            return;
        }
        Map<String, Object> locale = new HashMap<>();
        if (language != null) {
            locale.put("language", language);
        }
        if (timeZone != null) {
            locale.put("timeZone", timeZone);
        }
        msg.put("locale", locale);
    }

    /** The device's language as a BCP 47 tag ({@code pt-BR}); {@code null} when it gives none. */
    private static String deviceLanguage() {
        try {
            String locale = L10NManager.getInstance().getLocale();
            return locale == null || locale.trim().length() == 0 ? null : locale.replace('_', '-');
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The device's time zone ({@code America/Sao_Paulo}); {@code null} when it gives none. */
    private static String deviceTimeZone() {
        try {
            String id = TimeZone.getDefault().getID();
            return id == null || id.trim().length() == 0 ? null : id;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The host does not speak this client's protocol: nothing more goes out, and the shell is told once (EDT). */
    private void markOutdated() {
        if (outdated) {
            return;
        }
        outdated = true;
        stopPinging();
        hold.drop();
        if (onOutdated != null) {
            onOutdated.run();
        }
    }

    /**
     * Whether the session stopped for good — the host refused this client's protocol version, or another client took
     * the session over: it does not reconnect.
     */
    public boolean isOutdated() {
        return outdated;
    }

    /** Whether the session stopped because another client took it over (close {@value #CLOSE_SESSION_REPLACED}). */
    public boolean isReplaced() {
        return replaced;
    }

    /** Sends the keep-alive (event {@value #KEEP_ALIVE} of the browser) on the EDT, while the connection is open. */
    private synchronized void startPinging() {
        stopPinging();
        pinger = new Timer();
        pinger.schedule(new TimerTask() {
            @Override
            public void run() {
                CN.callSerially(() -> {
                    if (helloAnswered && !outdated) {
                        submit(BROWSER_VSID, KEEP_ALIVE, null);
                    }
                });
            }
        }, KEEP_ALIVE_INTERVAL_MS, KEEP_ALIVE_INTERVAL_MS);
    }

    private synchronized void stopPinging() {
        if (pinger != null) {
            pinger.cancel();
            pinger = null;
        }
    }

    /** Runs a task on the EDT after a delay; what it returns cancels it. */
    private static Runnable scheduleOnEdt(final Runnable task, long delayMs) {
        final Timer timer = new Timer();
        timer.schedule(new TimerTask() {
            @Override
            public void run() {
                timer.cancel();
                CN.callSerially(task);
            }
        }, delayMs);
        return timer::cancel;
    }

    /** Applies a server message on the EDT and notifies the shell; {@code key} deciphers its storage delta. */
    private void applyMessage(Map<String, Object> resp, Cn1Crypto key) {
        Object u = resp.get("uri");
        if (u != null) {
            uri = u.toString();
            persistIntent(uri);
        }
        List<String> received = new ArrayList<>();
        Object scopesObj = resp.get("scopes");
        if (scopesObj instanceof List) {
            for (Object o : (List<?>) scopesObj) {
                if (o instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> scope = (Map<String, Object>) o;
                    String vsid = applyScope(scopes, scope);
                    if (vsid != null) {
                        received.add(vsid);
                    }
                }
            }
        }
        List<String> released = vsids(resp.get("releasedViews"));
        List<String> active = resp.get("activeViews") instanceof List ? vsids(resp.get("activeViews")) : null;
        if (key != null) {
            applyStorageDelta(resp.get("storage"), key, clientStorage);
        }
        listener.onPush(received, released, active);
    }

    /**
     * Keeps a scope the host sent: one marked {@code "~": true} is a patch, merged into what {@code scopes} has — each
     * field it carries replaces the one before, a {@code null} removes it, and the fields it does not carry stay; any
     * other replaces it whole.
     *
     * @return its vsid, or {@code null} for an object with none
     */
    static String applyScope(Map<String, Map<String, Object>> scopes, Map<String, Object> scope) {
        Object id = scope.get("#");
        if (id == null) {
            return null;
        }
        String vsid = id.toString();
        Map<String, Object> before = scopes.get(vsid);
        Object mark = scope.get(PATCH);
        boolean patch = mark != null && "true".equals(mark.toString());
        Map<String, Object> after = new HashMap<>(patch && before != null ? before : scope);
        if (patch && before != null) {
            for (Map.Entry<String, Object> field : scope.entrySet()) {
                if (field.getValue() == null) {
                    after.remove(field.getKey());
                } else {
                    after.put(field.getKey(), field.getValue());
                }
            }
        } else {
            Iterator<Object> values = after.values().iterator();
            while (values.hasNext()) {
                if (values.next() == null) {
                    values.remove();
                }
            }
        }
        after.remove(PATCH);
        scopes.put(vsid, after);
        return vsid;
    }

    private static List<String> vsids(Object listObj) {
        List<String> out = new ArrayList<>();
        if (listObj instanceof List) {
            for (Object o : (List<?>) listObj) {
                if (o != null) {
                    out.add(o.toString());
                }
            }
        }
        return out;
    }

    /** Drops the scope of a view the shell let go of (EDT); the browser's scope stays. */
    public void forget(String vsid) {
        if (vsid != null && !BROWSER_VSID.equals(vsid)) {
            scopes.remove(vsid);
        }
    }

    /** Saves the last navigated path (except login) to restore the screen when reopening the app. */
    private void persistIntent(String u) {
        if (u == null || u.isEmpty() || u.contains("login")) {
            return;
        }
        Preferences.set(INTENT_PREF, u);
    }

    /**
     * Applies the server's storage deltas: deciphers the values with the connection key and stores them, or removes
     * the key when the value is {@code null} or empty.
     */
    static void applyStorageDelta(Object storageObj, Cn1Crypto key, Cn1ClientStorage clientStorage) {
        if (!(storageObj instanceof Map)) {
            return;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> delta = (Map<String, Object>) storageObj;
        applyStorageScope(Cn1ClientStorage.SESSION, delta.get(Cn1ClientStorage.SESSION), key, clientStorage);
        applyStorageScope(Cn1ClientStorage.PERSISTENT, delta.get(Cn1ClientStorage.PERSISTENT), key, clientStorage);
        applyStorageScope(Cn1ClientStorage.PERSISTENT_SECURE, delta.get(Cn1ClientStorage.PERSISTENT_SECURE), key,
                clientStorage);
    }

    private static void applyStorageScope(String storageScope, Object entriesObj, Cn1Crypto key,
            Cn1ClientStorage clientStorage) {
        if (!(entriesObj instanceof Map)) {
            return;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) entriesObj;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Object v = e.getValue();
            if (v instanceof String && !((String) v).isEmpty()) {
                String plain = key.decipher((String) v);
                if (plain != null) {
                    clientStorage.apply(storageScope, e.getKey(), plain);
                }
            } else {
                clientStorage.apply(storageScope, e.getKey(), null); // null/empty = removal
            }
        }
    }

    /**
     * vsid of the current screen: starts from the browser and <b>walks down the {@code contentViewId}
     * chain to the leaf</b>. The server nests the screens (browser → root → home → product/cart/receipt),
     * so the "current" screen is the deepest view without {@code contentViewId}.
     */
    public String currentScreenVsid() {
        Map<String, Object> browser = scopes.get(BROWSER_VSID);
        if (browser == null) {
            return null;
        }
        String vsid = str(browser.get("contentViewId"));
        for (int depth = 0; depth < 16 && vsid != null; depth++) {
            Map<String, Object> scope = scopes.get(vsid);
            String next = scope != null ? str(scope.get("contentViewId")) : null;
            if (next == null) {
                break;
            }
            vsid = next;
        }
        return vsid;
    }

    public Map<String, Object> scope(String vsid) {
        return vsid != null ? scopes.get(vsid) : null;
    }

    public Map<String, Map<String, Object>> allScopes() {
        return scopes;
    }

    public String uri() {
        return uri;
    }

    /** classId is the vsid prefix before the ':'. */
    public static String classIdOf(String vsid) {
        if (vsid == null) {
            return null;
        }
        int i = vsid.indexOf(':');
        return i > 0 ? vsid.substring(0, i) : vsid;
    }

    /**
     * Submits an event to the server (on the EDT): it waits in the queue until a connection takes it, and until the host
     * says it ran it. Refused while the page is not connected (from a drop until a handshake is answered): nothing is
     * queued, so nothing the user did meanwhile runs later; the page's own requests (its start, the keep-alive) are not
     * refused.
     *
     * @return whether it went
     */
    public boolean submit(String vsid, int eventCode, Map<String, Object> form) {
        if (outdated) {
            return false;
        }
        if (!takes(down, vsid, eventCode)) {
            kept.clear(); // what was typed for an event that does not go does not wait for the next one
            return false;
        }
        queue.add(vsid, eventCode, form, kept);
        kept.clear();
        flush(ws);
        return true;
    }

    /**
     * Holds what the user typed in a field of a view's form as its scope's value of it ({@code null} none), on the EDT:
     * a value the host writes back that differs from it is then a change. While the page is not connected none is
     * kept, and none for a view the session does not have.
     */
    public void setScopeField(String vsid, String name, Object value) {
        Map<String, Object> scope = scopes.get(vsid);
        if (outdated || down || scope == null) {
            return;
        }
        // a copy, as a scope the host sends is: what a view holds of the one before stays as it was
        Map<String, Object> after = new HashMap<String, Object>(scope);
        if (value == null) {
            after.remove(name);
        } else {
            after.put(name, value);
        }
        scopes.put(vsid, after);
    }

    /**
     * Keeps form data of a view for the page's next event, of any view (on the EDT): a field that goes with the next
     * event. While the page is not connected none is kept, as no event is.
     */
    public void keep(String vsid, Map<String, Object> form) {
        if (outdated || down) {
            return;
        }
        Map<String, Object> mine = kept.get(vsid);
        if (mine == null) {
            mine = new HashMap<String, Object>();
            kept.put(vsid, mine);
        }
        mine.putAll(form);
    }

    /**
     * Whether the page takes an event: always while connected; while not connected, only its own requests (its start,
     * the keep-alive), never one of a view's.
     */
    static boolean takes(boolean down, String vsid, int eventCode) {
        return !down || BROWSER_VSID.equals(vsid) && (eventCode == START || eventCode == KEEP_ALIVE);
    }

    /** Sends a message on {@code w}, its secrets ciphered with {@code key}; {@code false} when it did not go out. */
    private static boolean trySend(WebSocket w, Map<String, Object> msg, Cn1Crypto key) {
        if (key == null) {
            return false;
        }
        return trySend(w, JSONParser.mapToJson(cipherSecrets(msg, key)));
    }

    /** Sends a binary frame on {@code w} while it is the current connection and open; {@code false} otherwise. */
    private boolean trySendBinary(WebSocket w, byte[] frame) {
        if (w != ws || w.getReadyState() != WebSocketState.OPEN) {
            return false;
        }
        try {
            w.send(frame);
            return true;
        } catch (IllegalStateException closed) {
            return false;
        }
    }

    /**
     * Sends a text on {@code w} when it is open; {@code false} when it did not go out (no connection, or it closed
     * meanwhile: {@code WebSocket.send} throws when the connection is not open).
     */
    private static boolean trySend(WebSocket w, String text) {
        if (w == null || w.getReadyState() != WebSocketState.OPEN) {
            return false;
        }
        try {
            w.send(text);
            return true;
        } catch (IllegalStateException closed) {
            return false;
        }
    }

    /**
     * The message as it goes out: each {@link SecretValue} of its form ciphered with the key of the connection it goes
     * on — the current one, which the message waited for if it was submitted while the connection was down.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> cipherSecrets(Map<String, Object> msg, Cn1Crypto key) {
        Map<String, Object> out = new HashMap<>(msg);
        for (Map.Entry<String, Object> entry : msg.entrySet()) {
            if (entry.getValue() instanceof Map) {
                Map<String, Object> form = new HashMap<>((Map<String, Object>) entry.getValue());
                for (Map.Entry<String, Object> field : form.entrySet()) {
                    if (field.getValue() instanceof SecretValue) {
                        field.setValue(key.encipher(((SecretValue) field.getValue()).text));
                    }
                }
                out.put(entry.getKey(), form);
            }
        }
        return out;
    }

    // -- util --

    /**
     * Parses a JSON object keeping its {@code null} values: a {@code null} in a storage delta removes the key, and
     * Codename One's parser drops them unless asked to keep them.
     */
    static Map<String, Object> parse(String json) {
        try {
            JSONParser parser = new JSONParser();
            parser.setIncludeNullsInstance(true);
            Map<String, Object> parsed = parser.parseJSON(new InputStreamReader(
                    new ByteArrayInputStream(json.getBytes("UTF-8")), "UTF-8"));
            if (parsed == null) {
                throw new IllegalArgumentException("Not a JSON object");
            }
            return parsed;
        } catch (Exception e) {
            throw new RuntimeException("Invalid JSON", e);
        }
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
