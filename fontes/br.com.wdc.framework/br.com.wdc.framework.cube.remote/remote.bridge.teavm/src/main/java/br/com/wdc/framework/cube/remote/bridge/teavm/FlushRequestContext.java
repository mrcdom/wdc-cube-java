package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.teavm.jso.JSObject;

import br.com.wdc.framework.commons.locale.ClientLocale;

/**
 * Manages the WebSocket connection, the request queue, the keep-alive and the submitting state (the conformance
 * fixtures' README, {@code conformance/README.md}).
 * <p>
 * Every connection, the first one and each reconnection, starts with the handshake of protocol version
 * {@value Handshake#PROTOCOL}: the first message carries the last request the page saw answered, whether the page is
 * new, its address and the client's ephemeral P-256 key, and nothing else goes out before the host answers. The
 * answer says the last request the host ran: the queue drops what it ran and sends the rest again. Once both ends
 * derived the connection key ({@link DataSecurity}), the first message goes out at once — the requests that waited,
 * or a keep-alive when none did — with what the page keeps ({@code storage}) ciphered with that key. Every message
 * carries its {@code requestId}; the keep-alive is the browser's event {@code 2}, a request like any other.
 * <p>
 * A message that follows a step of the user's and says more is coming ({@code uri} with {@code "pending": true}) is
 * held, with the messages after it, until one comes without {@code "pending": true} or {@link #HOLD_LIMIT} ms pass;
 * then they are drawn in order, in one task, so the views draw once: the user sees the screen they were on, then the
 * new one with its data.
 */
public class FlushRequestContext {

    private static final int KEEP_ALIVE_INTERVAL = 15_000;
    /** The longest a navigation's message is held while the loads it started are pending (ms). */
    static final int HOLD_LIMIT = 1000;

    /** The browser view's code of the keep-alive. */
    static final int KEEP_ALIVE_EVENT = 2;

    static final int CLOSE_SESSION_INVALID = 4001;
    static final int CLOSE_UNSUPPORTED_PROTOCOL = 4002;
    /** Another tab or window took the session over: this page stops, and does not reconnect. */
    static final int CLOSE_SESSION_REPLACED = 4004;

    /** Where the current connection is. */
    private enum Phase {
        /** No connection. */
        CLOSED,
        /** The client's key went out (or is being made); waiting for the host's. */
        HANDSHAKE,
        /** The host answered: deriving the connection key and ciphering what the page keeps. */
        KEYING,
        /** The first message after the handshake went out; requests flow. */
        CONNECTED,
        /** The page stopped (out of date, no cryptography, session taken over): it does not reconnect. */
        STOPPED
    }

    private final ScopeCoordinator app;
    private final Browser browser;

    private Browser.Socket socket;
    private final Map<Long, Map<String, Object>> requestMap = new LinkedHashMap<>();
    private final Set<Long> userRequestIds = new HashSet<>();
    /**
     * The step of the user's each message belongs to: {@code true} when it ends the step (it answers the user's first
     * request still open), {@code false} when it comes during it (an action's progress). A message outside a step has
     * none.
     */
    private final Map<Map<String, Object>, Boolean> stepEnds = new IdentityHashMap<>();
    /** Whether the step of the user's that runs already made its entry in the browser's history. */
    private boolean stepAddressShown;

    long lastSentRequestId = -1;
    long requestCount = 0;
    long lastProcessedId = -1;
    /**
     * Whether the host answered a handshake of this page, on any of its sockets. Until then none of the page's requests
     * went out, so the host ran none of them: the handshake says the page is new ({@code newPage}). After it, the page
     * is not new, even when it saw no request answered: what it sent on a socket that dropped may have run.
     */
    private boolean pageAnswered;
    /** The request of the last Back or Forward whose answer has not been drawn; {@code -1} when none waits. */
    private long historyRequestId = -1;
    /**
     * Whether the page is not connected: from the moment its socket drops until a handshake is answered. Meanwhile the
     * page takes no event of its views (see {@link ScopeCoordinator#submit}). A page that never connected yet is not
     * down: its start waits for the first connection.
     */
    boolean down;
    private int keepAliveHandler = 0;
    private int pendingKeepAlive = 0;
    private int submittingTimer = 0;
    private int submittingTimeout = 0;
    private Phase phase = Phase.CLOSED;
    private JSObject keyPair;
    /** What the host sent while the connection key was being derived, drawn once it is. */
    private final List<String> heldMessages = new ArrayList<>();
    /** The messages held since a navigation said more is coming, in the order received; empty when none is. */
    private final List<Map<String, Object>> heldNavigation = new ArrayList<>();
    private int holdTimer = 0;
    /** Whether the first message after the handshake is still to go: it goes even with nothing queued. */
    private boolean firstMessageDue;
    /** What the page keeps, ciphered with the connection key, for the first message after the handshake. */
    private Map<String, Object> storageForTheHost;
    /** The language and time zone the last message told on this connection; {@code null} before the first. */
    private ClientLocale localeSent;

    public FlushRequestContext(ScopeCoordinator app) {
        this.app = app;
        this.browser = app.browser;
        // a page back on screen checks its connection at once: a socket the system dropped while it was hidden is
        // found then, not at the next keep-alive
        this.browser.onVisible(this::keepAliveNow);
    }

    public void submit(Map<String, Object> formMap, String vsid, int eventId, boolean silent) {
        cancelPendingKeepAlive();

        long requestId = requestCount++;
        formMap.put("requestId", requestId);
        @SuppressWarnings("unchecked")
        List<String> events = (List<String>) formMap.get("event");
        if (events == null) {
            events = new ArrayList<>();
            formMap.put("event", events);
        }
        events.add(vsid + ":" + eventId);

        requestMap.put(requestId, formMap);
        if (!silent) {
            userRequestIds.add(requestId);
        }

        resetKeepAliveTimer();
        flush();
    }

    /** The request just submitted is a Back or Forward of the browser's: its answer gives the entry the browser is at. */
    void historyRequested() {
        historyRequestId = requestCount - 1;
    }

    /** The keep-alive: the browser's event {@value #KEEP_ALIVE_EVENT}, with nothing the user typed. */
    private void submitKeepAlive() {
        submit(new LinkedHashMap<>(), ScopeCoordinator.BROWSER_VSID, KEEP_ALIVE_EVENT, true);
    }

    /** A flush is ciphering the secrets of its message: the next one waits for it, so requests go in order. */
    private boolean flushing;
    private boolean flushAgain;

    @SuppressWarnings("unchecked")
    public void flush() {
        if (phase != Phase.CONNECTED || socket == null || !socket.isOpen()) {
            return;
        }
        if (flushing) {
            flushAgain = true;
            return;
        }
        // the first message after the handshake goes even with nothing queued: it brings what the page keeps
        if (firstMessageDue && lastSentRequestId + 1 >= requestCount) {
            submitKeepAlive();
            return;
        }

        Map<String, Object> requestObj = new LinkedHashMap<>();
        List<String> allEvents = new ArrayList<>();
        long lastId = -1;

        for (long i = lastSentRequestId + 1; i < requestCount; i++) {
            Map<String, Object> requestItemObj = requestMap.get(i);
            if (requestItemObj == null) {
                continue;
            }

            for (Map.Entry<String, Object> entry : requestItemObj.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();
                if (value == null || "requestId".equals(key)) {
                    continue;
                }
                if ("event".equals(key)) {
                    allEvents.addAll((List<String>) value);
                } else if (value instanceof Map<?, ?> valueMap) {
                    var formData = (Map<String, Object>) requestObj.computeIfAbsent(key, k -> new LinkedHashMap<>());
                    formData.putAll((Map<String, Object>) valueMap);
                } else {
                    requestObj.put(key, value);
                }
            }
            lastId = i;
        }

        if (lastId < 0) {
            return;
        }
        requestObj.put("event", allEvents);
        requestObj.put("requestId", lastId);

        var secrets = secretsOf(requestObj);
        if (secrets.isEmpty()) {
            send(requestObj, lastId);
            return;
        }
        // secrets ciphered now, with the key of the connection they go on
        flushing = true;
        var onSocket = socket;
        long sentId = lastId;
        cipherSecrets(secrets, 0, () -> {
            flushing = false;
            if (socket == onSocket && phase == Phase.CONNECTED && socket.isOpen()) {
                send(requestObj, sentId);
            }
            // otherwise the connection changed meanwhile: these go again after the next handshake
            if (flushAgain) {
                flushAgain = false;
                flush();
            }
        });
    }

    /**
     * Tells the host the page's language and time zone in the first message after the handshake, and again when either
     * changed since; values the page does not know are left out, and so is the field.
     */
    private void addLocale(Map<String, Object> requestObj) {
        ClientLocale told = null;
        try {
            told = app.locale.get();
        } catch (RuntimeException e) {
            app.browser.warn("The page's language and time zone could not be read: " + e);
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
            requestObj.put("locale", locale);
        }
    }

    private void send(Map<String, Object> requestObj, long lastId) {
        lastSentRequestId = lastId;
        if (firstMessageDue) {
            firstMessageDue = false;
            localeSent = null;
            if (storageForTheHost != null) {
                requestObj.put("storage", storageForTheHost);
                storageForTheHost = null;
            }
        }
        addLocale(requestObj);
        socket.send(JsonParser.stringify(requestObj));
        if (!userRequestIds.isEmpty()) {
            setSubmitting(true);
        }
    }

    /** The form fields of the message that hold a secret: [form, field name] pairs. */
    @SuppressWarnings("unchecked")
    private static List<Object[]> secretsOf(Map<String, Object> requestObj) {
        var secrets = new ArrayList<Object[]>();
        for (var value : requestObj.values()) {
            if (value instanceof Map<?, ?> form) {
                for (var field : ((Map<String, Object>) form).entrySet()) {
                    if (field.getValue() instanceof SecretValue) {
                        secrets.add(new Object[] { form, field.getKey() });
                    }
                }
            }
        }
        return secrets;
    }

    /** Ciphers each secret in place, one after the other, then runs {@code done}. */
    @SuppressWarnings("unchecked")
    private void cipherSecrets(List<Object[]> secrets, int index, Runnable done) {
        if (index == secrets.size()) {
            done.run();
            return;
        }
        var form = (Map<String, Object>) secrets.get(index)[0];
        var name = (String) secrets.get(index)[1];
        var secret = (SecretValue) form.get(name);
        app.dataSecurity.cipher(secret.text, ciphered -> {
            form.put(name, ciphered);
            cipherSecrets(secrets, index + 1, done);
        });
    }

    public void open(String url) {
        if (phase == Phase.STOPPED || socket != null && socket.isOpenOrConnecting()) {
            return;
        }

        browser.log("WebSocket opening: " + url);

        // What a connection this bridge let go of still says — a late close, an error after the close — is about no
        // page: only the current connection's events are handled
        var listener = new Browser.SocketListener() {

            Browser.Socket opened;

            @Override
            public void onOpen() {
                if (opened == socket) {
                    handleOpen();
                }
            }

            @Override
            public void onClose(int code) {
                if (opened == socket) {
                    handleClose(code);
                }
            }

            @Override
            public void onError() {
                if (opened == socket) {
                    handleError();
                }
            }

            @Override
            public void onMessage(String data) {
                if (opened == socket) {
                    handleMessage(data);
                }
            }
        };
        socket = browser.openSocket(url, listener);
        listener.opened = socket;
    }

    public void close() {
        if (socket != null) {
            socket.close();
            socket = null;
        }
    }

    /** Whether the page stopped: it sends nothing more and does not reconnect. */
    public boolean isStopped() {
        return phase == Phase.STOPPED;
    }

    // -- WebSocket event handlers --

    private void handleOpen() {
        browser.log("WebSocket connected; handshake (protocol " + Handshake.PROTOCOL + ")");
        var opened = socket;
        phase = Phase.HANDSHAKE;
        app.dataSecurity.forgetKey();
        browser.newKeyPair((pair, clientKey) -> {
            if (opened != socket || phase != Phase.HANDSHAKE) {
                return;
            }
            keyPair = pair;
            opened.send(JsonParser
                    .stringify(Handshake.hello(app.id, lastProcessedId, !pageAnswered, app.path, clientKey)));
        }, reason -> {
            // without cryptography (a page on plain HTTP with no fallback) the session can't be secured, and a host
            // refuses a handshake without a key: stop, and tell the user why
            browser.warn("[FlushRequestContext] no cryptography, the session cannot be secured: " + reason);
            stop(app.insecureMessage);
        });
    }

    /** The first message from the host on a connection: the answer to the handshake. */
    private void handleHandshakeAnswer(String data) {
        var opened = socket;
        var answer = JsonParser.parseObject(data);
        switch (Handshake.read(answer)) {
            case REFUSED -> outdated(answer);
            case ACCEPTED -> {
                var pair = keyPair;
                keyPair = null;
                if (pair == null) {
                    failHandshake(opened, "an answer before the handshake");
                    return;
                }
                pageAnswered = true;
                down = false;
                app.reconnectController.connected();
                app.sessionAccepted();
                phase = Phase.KEYING;
                handshakeAnswered(Handshake.answeredRequestId(answer));
                hold(answer);
                browser.deriveKey(pair, Handshake.serverKey(answer), app.id,
                        key -> handleConnectionKey(opened, key),
                        reason -> failHandshake(opened, reason));
            }
            case UNEXPECTED -> failHandshake(opened, "not an answer to the handshake: " + data);
        }
    }

    /**
     * The answer to a handshake says the last request the host ran: the queue drops up to there and sends the rest
     * again. A number above every request of the page — the host ran, under this session id, another page's — makes
     * the page number its next request after it, or the host would take it for one it already ran.
     */
    private void handshakeAnswered(long answered) {
        lastSentRequestId = answered;
        if (answered >= requestCount) {
            requestCount = answered + 1;
        }
        dropAnswered(answered);
    }

    /** The host ran the requests up to {@code answered}: they leave the queue. */
    private void dropAnswered(long answered) {
        for (long i = lastProcessedId + 1; i <= answered; i++) {
            requestMap.remove(i);
            userRequestIds.remove(i);
            lastProcessedId = i;
        }
    }

    /** The connection agreed on its key: the first message goes out, with what the page keeps. */
    private void handleConnectionKey(Browser.Socket opened, JSObject key) {
        if (opened != socket || phase != Phase.KEYING) {
            return;
        }
        app.dataSecurity.useKey(key);
        app.storageForTheHost(storage -> {
            if (opened != socket || phase != Phase.KEYING) {
                return;
            }
            storageForTheHost = storage;
            phase = Phase.CONNECTED;
            app.isConnected = true;
            initKeepAliveChecks();
            firstMessageDue = true;
            flush();

            var held = new ArrayList<>(heldMessages);
            heldMessages.clear();
            for (var message : held) {
                handleMessage(message);
            }
        });
    }

    private void failHandshake(Browser.Socket opened, String reason) {
        browser.error("[FlushRequestContext] handshake failed: " + reason);
        if (opened == socket && opened != null) {
            opened.close();
        }
    }

    /** The host does not speak this client's protocol version: no reconnection; the user is told to reload. */
    private void outdated(Map<String, Object> refusal) {
        browser.warn("[FlushRequestContext] the host speaks protocol " + refusal.get("protocols") + ", this page "
                + Handshake.PROTOCOL + ": the page is out of date");
        stop(app.outdatedMessage);
    }

    /** Stops for good — no reconnection — and tells the user {@code message}, through the browser's alert. */
    void stop(String message) {
        phase = Phase.STOPPED;
        var closing = socket;
        socket = null;
        if (closing != null) {
            closing.close();
        }
        keyPair = null;
        heldMessages.clear();
        dropHeldNavigation();
        app.clientFiles.clear();
        storageForTheHost = null;
        firstMessageDue = false;
        app.dataSecurity.forgetKey();
        app.isConnected = false;
        stopKeepAliveChecks();
        cancelPendingKeepAlive();
        userRequestIds.clear();
        stepEnds.clear();
        stepAddressShown = false;
        setSubmitting(false);
        app.reconnectController.close();
        app.showStopped(message);
    }

    private void handleClose(int code) {
        browser.warn("WebSocket closed: " + code);
        if (phase == Phase.STOPPED) {
            return;
        }
        if (code == CLOSE_UNSUPPORTED_PROTOCOL) {
            stop(app.outdatedMessage);
            return;
        }
        if (code == CLOSE_SESSION_REPLACED) {
            browser.warn("[FlushRequestContext] another tab or window took the session over");
            stop(app.takenOverMessage);
            return;
        }
        if (code == CLOSE_SESSION_INVALID) {
            releaseHeldNavigation();
            disconnected();
            app.sessionInvalid();
            return;
        }
        handleDisconnect();
    }

    private void handleError() {
        browser.error("WebSocket error");
        if (phase == Phase.STOPPED) {
            return;
        }
        handleDisconnect();
    }

    /**
     * The connection dropped: what a pending navigation held is drawn first — those messages arrived whole —, then the
     * page connects again. A browser may tell a drop twice (an error, then the close): it is one attempt, since the
     * second comes from a socket this bridge let go of.
     */
    private void handleDisconnect() {
        releaseHeldNavigation();
        disconnected();
        app.reconnectController.reconnect();
    }

    private void disconnected() {
        var closing = socket;
        socket = null;
        // a page a handshake answered is down, and what its views set for an event that has not gone is dropped; a page
        // never answered is not down: its start waits for the first connection
        if (pageAnswered) {
            down = true;
            app.dropForm();
        }
        if (closing != null && closing.isOpenOrConnecting()) {
            closing.close();
        }
        phase = Phase.CLOSED;
        keyPair = null;
        heldMessages.clear();
        storageForTheHost = null;
        firstMessageDue = false;
        flushing = false;
        flushAgain = false;
        app.dataSecurity.forgetKey();
        app.isConnected = false;
        stopKeepAliveChecks();
        cancelPendingKeepAlive();
        userRequestIds.clear();
        stepEnds.clear();
        stepAddressShown = false;
        setSubmitting(false);
    }

    @SuppressWarnings("unchecked")
    private void handleMessage(String data) {
        switch (phase) {
            case HANDSHAKE -> {
                handleHandshakeAnswer(data);
                return;
            }
            case KEYING -> {
                heldMessages.add(data);
                return;
            }
            case CLOSED, STOPPED -> {
                return;
            }
            case CONNECTED -> {
                // handled below
            }
        }

        Map<String, Object> response = JsonParser.parseObject(data);
        if (response.isEmpty()) {
            return;
        }
        if (Handshake.UNSUPPORTED_PROTOCOL.equals(response.get("error"))) {
            outdated(response);
            return;
        }

        // the host answered after the handshake: the session works, and the count of attempts starts over
        if (app.reconnectController.count > 0) {
            app.reconnectController.reset();
        }

        long answered = Handshake.answeredRequestId(response);
        if (!userRequestIds.isEmpty() && answered >= 0) {
            stepEnds.put(response, Collections.min(userRequestIds) <= answered);
        }
        dropAnswered(answered);
        if (response.get("fileRequests") instanceof List<?> requests && !requests.isEmpty()) {
            // the presenter waits for these, and its answer for it: they go now, also while the message is held
            var on = socket;
            app.clientFiles.answer(requests, frame -> {
                if (socket != on || phase != Phase.CONNECTED || !on.isOpen()) {
                    return false;
                }
                on.sendBinary(frame);
                return true;
            });
        }
        hold(response);

        flush();
        // a held screen stays busy: the user does not act on a screen whose data is still coming
        setSubmitting(!userRequestIds.isEmpty() || !heldNavigation.isEmpty());
    }

    // -- Hold of a pending navigation --

    /**
     * Draws {@code response}, or holds it: a message that follows a step of the user's (the host sends {@code uri}
     * with it) and says more is coming is held, with the ones after it, until one does not say so or
     * {@link #HOLD_LIMIT} ms pass.
     */
    private void hold(Map<String, Object> response) {
        boolean pending = Boolean.TRUE.equals(response.get("pending"));
        if (!heldNavigation.isEmpty()) {
            heldNavigation.add(response);
            if (!pending) {
                releaseHeldNavigation();
            }
            return;
        }
        if (pending && response.get("uri") instanceof String) {
            heldNavigation.add(response);
            holdTimer = browser.setTimeout(this::releaseHeldNavigation, HOLD_LIMIT);
            return;
        }
        draw(response);
    }

    /** Draws what a pending navigation held, in order, in this one task: the views draw once. */
    private void releaseHeldNavigation() {
        if (holdTimer != 0) {
            browser.clearTimeout(holdTimer);
            holdTimer = 0;
        }
        if (heldNavigation.isEmpty()) {
            return;
        }
        var held = new ArrayList<>(heldNavigation);
        heldNavigation.clear();
        for (var response : held) {
            draw(response);
        }
        setSubmitting(!userRequestIds.isEmpty());
    }

    /** Forgets what a pending navigation held: the page stops. */
    private void dropHeldNavigation() {
        if (holdTimer != 0) {
            browser.clearTimeout(holdTimer);
            holdTimer = 0;
        }
        heldNavigation.clear();
    }

    @SuppressWarnings("unchecked")
    private void draw(Map<String, Object> response) {
        // while a Back or Forward waits for its answer, the browser is at the entry the user went to: an address from
        // before that answer (the one the answer to a handshake brings) changes nothing
        Boolean step = stepEnds.remove(response);
        if (response.get("uri") instanceof String uri
                && (historyRequestId < 0 || Handshake.answeredRequestId(response) >= historyRequestId)) {
            // the page's first address, and the answer to a Back, take the place of the browser's entry; so does every
            // address of a step after the one that made its entry (an action's progress, and then its answer): one
            // entry per step
            // and so does an address the host marks ({@code uriReplace}), and the entries before it of the places it
            // names ({@code uriReplaceUnder}): it may step back instead, onto the entry it equals
            Set<String> asked = null;
            if (Boolean.TRUE.equals(response.get("uriReplace")) && historyRequestId < 0) {
                asked = new HashSet<>();
                // a list of texts: anything else names no place
                if (response.get("uriReplaceUnder") instanceof List<?> under) {
                    for (var name : under) {
                        if (name instanceof String text) {
                            asked.add(text);
                        }
                    }
                }
            }
            // and so does the host's address after a Back or Forward made while the page was not connected, which the host
            // never saw
            boolean replace = asked != null || historyRequestId >= 0 || app.addressMovedWhileDown
                    || (step != null && stepAddressShown);
            if (app.showAddress(uri, replace, asked) && step != null) {
                stepAddressShown = true;
            }
            app.addressMovedWhileDown = false;
            historyRequestId = -1;
        }
        if (Boolean.TRUE.equals(step)) {
            stepAddressShown = false;
        }

        if (response.get("scopes") instanceof List<?> list) {
            app.applyScopes(list);
        }

        // what the host changed in the page's storage: kept when its message is drawn, after its scopes (a message held
        // for its loads, when the hold is released)
        if (response.get("storage") instanceof Map<?, ?> storageDelta) {
            app.applyStorageDelta((Map<String, Object>) storageDelta);
        }

        // after the scopes that let go of them
        if (response.get("releasedViews") instanceof List<?> releasedList) {
            app.viewGarbageCollector.released(releasedList);
        }

        if (response.get("activeViews") instanceof List<?> activeList) {
            app.viewGarbageCollector.active(activeList);
        }
    }

    // -- Keep alive --

    private void initKeepAliveChecks() {
        stopKeepAliveChecks();
        keepAliveHandler = browser.setTimeout(this::keepAlive, KEEP_ALIVE_INTERVAL);
    }

    private void stopKeepAliveChecks() {
        if (keepAliveHandler != 0) {
            browser.clearTimeout(keepAliveHandler);
            keepAliveHandler = 0;
        }
    }

    private void keepAliveNow() {
        cancelPendingKeepAlive();
        if (phase == Phase.CONNECTED && socket != null && socket.isOpen()) {
            pendingKeepAlive = browser.setTimeout(() -> {
                pendingKeepAlive = 0;
                if (phase == Phase.CONNECTED && socket != null && socket.isOpen()) {
                    submitKeepAlive();
                }
            }, 80);
        }
    }

    private void cancelPendingKeepAlive() {
        if (pendingKeepAlive != 0) {
            browser.clearTimeout(pendingKeepAlive);
            pendingKeepAlive = 0;
        }
    }

    private void resetKeepAliveTimer() {
        if (keepAliveHandler != 0) {
            stopKeepAliveChecks();
            keepAliveHandler = browser.setTimeout(this::keepAlive, KEEP_ALIVE_INTERVAL);
        }
    }

    private void keepAlive() {
        keepAliveHandler = 0;
        keepAliveNow();
        keepAliveHandler = browser.setTimeout(this::keepAlive, KEEP_ALIVE_INTERVAL);
    }

    // -- Submitting state --

    private void setSubmitting(boolean value) {
        if (value) {
            if (submittingTimer == 0) {
                submittingTimer = browser.setTimeout(() -> {
                    submittingTimer = 0;
                    applySubmitting(true);
                }, 200);
            }
            if (submittingTimeout == 0) {
                submittingTimeout = browser.setTimeout(() -> {
                    submittingTimeout = 0;
                    setSubmitting(false);
                }, 15_000);
            }
        } else {
            if (submittingTimer != 0) {
                browser.clearTimeout(submittingTimer);
                submittingTimer = 0;
            }
            if (submittingTimeout != 0) {
                browser.clearTimeout(submittingTimeout);
                submittingTimeout = 0;
            }
            applySubmitting(false);
        }
    }

    private void applySubmitting(boolean value) {
        var scope = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (scope != null) {
            var values = scope.getValues();
            Object current = values.get("submitting");
            boolean currentVal = current instanceof Boolean b && b;
            if (currentVal != value) {
                values.put("submitting", value);
                scope.forceUpdate();
            }
        }
    }
}
