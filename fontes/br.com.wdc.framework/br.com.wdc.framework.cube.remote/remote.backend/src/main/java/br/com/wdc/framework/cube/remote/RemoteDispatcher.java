package br.com.wdc.framework.cube.remote;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.security.ChannelCrypto;

/**
 * The remote protocol between the sockets and the sessions, with no web server: a route hands it each socket of a
 * session ({@link #connected}), each message ({@link #received}) and each close ({@link #closed}); the
 * {@code framework-cube-remote-backend-javalin} module does it on Javalin.
 * <p>
 * A socket's path carries only its session's route ({@link RemoteAppSecurity#routeOf}), which opens nothing: the socket
 * waits, holding no session, for its handshake, which proves the session with the whole id (its second half is the
 * host's signature of the first) and must come within {@link #HANDSHAKE_TIMEOUT}. Then the dispatcher agrees the
 * connection's key, makes the session from the first message after the handshake — with what the client keeps and the
 * address it is at —, refuses a client of another version, and releases a session that does not outlive its connection
 * when the socket closes. A session has one connection: a new socket whose handshake proves the same id takes it over,
 * and the one it replaces is closed with {@link RemoteProtocol#CLOSE_SESSION_REPLACED}.
 */
public final class RemoteDispatcher {

    private static final Log LOG = Log.getLogger(RemoteDispatcher.class);

    private static final Gson GSON = new GsonBuilder()
            .serializeNulls()
            .setObjectToNumberStrategy(ToNumberPolicy.DOUBLE)
            .create();

    private static final TypeToken<Map<String, Object>> REQUEST_TYPE = new TypeToken<Map<String, Object>>() {};

    private final RemoteApplicationRegistry<? extends RemoteApplication> registry;
    private final RemoteAppSecurity security;

    /** How long a socket may go without its handshake: then it is closed, and holds nothing more here. */
    public static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(10);

    /** The sessions' endpoints, by route: one is made only by a handshake that proved its session's id. */
    private final ConcurrentHashMap<String, Endpoint> endpoints = new ConcurrentHashMap<>();

    /** A socket that has not sent its handshake yet: its route, and the close that comes if the handshake does not. */
    private record Waiting(String route, Registration timeout) {
    }

    /** The sockets waiting for their handshake, by connection id. */
    private final ConcurrentHashMap<String, Waiting> waiting = new ConcurrentHashMap<>();

    public RemoteDispatcher(RemoteApplicationRegistry<? extends RemoteApplication> registry) {
        this.registry = registry;
        this.security = registry.getSecurity();
    }

    /**
     * A socket opened on {@code route}, the route of the session its handshake will prove: it waits for that handshake,
     * holding no session, at most {@link #HANDSHAKE_TIMEOUT}. One whose route is no route's shape is closed with
     * {@link RemoteProtocol#CLOSE_SESSION_INVALID}.
     */
    public void connected(String route, WebSocketConnection connection) {
        if (!RemoteAppSecurity.isRoute(route)) {
            LOG.warn("WebSocket connection rejected: its path carries no session route");
            closeQuietly(connection, RemoteProtocol.CLOSE_SESSION_INVALID, "reload_required");
            return;
        }
        this.waiting.put(connection.id(), new Waiting(route, this.closeUnlessHandshaken(connection)));
        LOG.debug("WebSocket connection opened for session {} (wsId: {}): waiting for its handshake",
                RemoteAppSecurity.logName(route), connection.id());
    }

    private Registration closeUnlessHandshaken(WebSocketConnection connection) {
        ScheduledExecutor scheduler;
        try {
            scheduler = this.registry.scheduler();
        } catch (IllegalStateException notStarted) {
            return Registration.noop();
        }
        return scheduler.schedule(() -> {
            if (this.waiting.remove(connection.id()) != null) {
                LOG.debug("WebSocket {} closed: no handshake in {}", connection.id(), HANDSHAKE_TIMEOUT);
                closeQuietly(connection, RemoteProtocol.CLOSE_POLICY_VIOLATION, "handshake_timeout");
            }
        }, HANDSHAKE_TIMEOUT);
    }

    /**
     * The first message of a socket that is waiting: the handshake that proves its session, which takes the session's
     * endpoint over and is then carried out there. Anything else is refused, and the socket closed: a message before
     * the handshake, or a handshake of another version, as a client this host cannot talk to; an id that is not the
     * host's, or not of the socket's route, with {@link RemoteProtocol#CLOSE_SESSION_INVALID}. A message the protocol
     * does not know is discarded, and the socket goes on waiting.
     */
    private void firstMessage(Waiting waits, WebSocketConnection connection, String text) {
        long started = System.nanoTime();
        var request = parse(waits.route(), text);
        if (request == null) {
            this.registry.messageHandled(System.nanoTime() - started, true);
            return;
        }
        var version = RemoteProtocol.versionOf(request.get("protocol"));
        if (!RemoteProtocol.isHandshake(request) || version == null || !RemoteProtocol.SUPPORTED.contains(version)) {
            // the socket is closed, and goes on waiting until its close comes: it takes nothing meanwhile
            LOG.warn("WebSocket refused: protocol {} for session {}", version, RemoteAppSecurity.logName(waits.route()));
            refuse(connection, request);
            this.registry.messageHandled(System.nanoTime() - started, true);
            return;
        }
        if (this.waiting.remove(connection.id()) == null) {
            return; // closed, or timed out, meanwhile
        }
        waits.timeout()
                .remove();
        var appId = RemoteProtocol.sessionIdOf(request);
        if (!waits.route()
                .equals(RemoteAppSecurity.routeOf(appId)) || !this.security.isSessionId(appId)) {
            LOG.warn("WebSocket refused: its handshake proves no session of its route");
            closeQuietly(connection, RemoteProtocol.CLOSE_SESSION_INVALID, "reload_required");
            this.registry.messageHandled(System.nanoTime() - started, true);
            return;
        }
        // The connection takes the session's endpoint over in the same step that finds it: a close of the previous
        // connection, coming at the same time, then sees it superseded and leaves the endpoint in place
        var replaced = new WebSocketConnection[1];
        var endpoint = this.endpoints.compute(waits.route(), (route, current) -> {
            var taken = current != null ? current : new Endpoint(route, appId);
            replaced[0] = taken.takeOver(connection);
            return taken;
        });
        endpoint.letGoOfReplaced(replaced[0]);
        endpoint.onMessage(connection, request, started);
    }

    /** A message came on {@code connection}, a socket of {@code route}. */
    public void received(String route, WebSocketConnection connection, String text) {
        var waits = this.waiting.get(connection.id());
        if (waits != null) {
            this.firstMessage(waits, connection, text);
            return;
        }
        var endpoint = this.endpoints.get(route);
        if (endpoint != null) {
            endpoint.onMessage(connection, text);
        }
    }

    /**
     * A binary frame came on {@code connection}, a socket of {@code route}: a piece of a file the session asked its
     * client for ({@code "fileRequests"}). One before the connection's handshake, or on a connection replaced, is dropped.
     */
    public void receivedBinary(String route, WebSocketConnection connection, ByteBuffer frame) {
        var endpoint = this.endpoints.get(route);
        if (endpoint != null) {
            endpoint.onBinary(connection, frame);
        }
    }

    /** The socket {@code connection}, of {@code route}, closed. */
    public void closed(String route, WebSocketConnection connection) {
        var waits = this.waiting.remove(connection.id());
        if (waits != null) {
            waits.timeout()
                    .remove();
            return;
        }
        var endpoint = this.endpoints.get(route);
        if (endpoint != null) {
            endpoint.onClose(connection);
        }
    }

    /**
     * Whether the error is the connection's: the socket's input or output failing ({@code IOException} — a closed
     * channel, a broken pipe, a reset), alone or as the cause of another. The client went away, or the network dropped
     * it: routine, and nothing failed in the session. The host's own wrapper ({@link ResponseNotSent}) is not one; its
     * cause may be.
     */
    public static boolean isDisconnection(Throwable error) {
        var e = error;
        for (int depth = 0; e != null && depth < 16; depth++, e = e.getCause() == e ? null : e.getCause()) {
            if (e instanceof IOException && !(e instanceof ResponseNotSent)) {
                return true;
            }
        }
        return false;
    }

    // :: One session's endpoint

    private final class Endpoint {

        private final String route;
        private final String appId;

        /** The connection the session is on: set when a connection takes the endpoint over, cleared when it closes. */
        private WebSocketConnection connection;
        /** The key the current connection agreed on; {@code null} until its handshake. */
        private byte[] channelKey;
        /** The current connection's handshake, which a session made from the message after it reads. */
        private Map<String, Object> handshake;
        /** Whether the first message after the handshake (with what the client keeps) is still to come. */
        private boolean bootstrapDue;

        Endpoint(String route, String appId) {
            this.route = route;
            this.appId = appId;
        }

        /**
         * The connection becomes the session's: until its handshake it has no key. In one step with the handshake's
         * check, so a handshake of the connection replaced, still under way, never puts its key or its socket in place
         * of this one's.
         *
         * @return the connection it replaced, or {@code null}
         */
        synchronized WebSocketConnection takeOver(WebSocketConnection taking) {
            var previous = this.connection;
            this.connection = taking;
            this.channelKey = null;
            this.handshake = null;
            this.bootstrapDue = false;
            return previous;
        }

        private synchronized boolean isCurrent(WebSocketConnection candidate) {
            return this.connection != null && this.connection.id().equals(candidate.id());
        }

        /**
         * The session lets go of the connection a newer one replaced, which is closed with
         * {@link RemoteProtocol#CLOSE_SESSION_REPLACED}: a page still open on it (a duplicated tab) stops and tells its
         * user, and does not reconnect, which would take the session back from the other.
         */
        void letGoOfReplaced(WebSocketConnection replaced) {
            if (replaced == null) {
                return;
            }
            var app = registry.get(this.appId);
            if (app != null) {
                app.getRemote()
                        .detach(replaced);
            }
            try {
                replaced.close(RemoteProtocol.CLOSE_SESSION_REPLACED, "session_replaced");
            } catch (Exception alreadyClosed) {
                LOG.debug("The replaced connection of session {} was closed already", RemoteAppSecurity.logName(this.appId));
            }
        }

        void onMessage(WebSocketConnection from, String text) {
            if (!this.isCurrent(from)) {
                return; // a connection a newer one replaced
            }
            long started = System.nanoTime();
            var request = parse(this.route, text);
            if (request == null) {
                registry.messageHandled(System.nanoTime() - started, true);
                return;
            }
            this.onMessage(from, request, started);
        }

        /**
         * A message read: every message counts, the handshake and the ones unreadable, refused or failed too — one not
         * carried out is a failure, a client that drops while it is answered is not.
         */
        void onMessage(WebSocketConnection from, Map<String, Object> request, long started) {
            boolean failed = true;
            try {
                if (RemoteProtocol.isHandshake(request)) {
                    failed = !this.handshake(from, request);
                } else if (!this.hasHandshake(from)) {
                    refuse(from, request);
                } else {
                    failed = !this.deliver(from, request);
                }
            } catch (CapacityExceededException full) {
                LOG.warn("WebSocket rejected (capacity exceeded) for session: {}", RemoteAppSecurity.logName(this.appId));
                closeQuietly(from, RemoteProtocol.CLOSE_CAPACITY_EXCEEDED, "capacity_exceeded");
            } catch (Exception e) {
                if (isDisconnection(e)) {
                    LOG.debug("Session {}: the client dropped while it was answered", RemoteAppSecurity.logName(this.appId));
                    failed = false;
                } else {
                    LOG.error("Unexpected error in WebSocket message handler", e);
                }
            } finally {
                registry.messageHandled(System.nanoTime() - started, failed);
            }
        }

        /**
         * A piece of a file the host asked for: read only from the connection the session is attached to, which is the
         * one its requests went to.
         */
        void onBinary(WebSocketConnection from, ByteBuffer frame) {
            if (!this.hasHandshake(from)) {
                return;
            }
            var app = registry.get(this.appId);
            if (app != null && app.getRemote()
                    .isAttachedTo(from)) {
                app.getRemote()
                        .receiveFile(frame);
            }
        }

        private synchronized boolean hasHandshake(WebSocketConnection from) {
            return this.isCurrent(from) && this.channelKey != null;
        }

        /**
         * The first message of a connection: {@code {"requestId": <last answered>, "protocol": 3, "clientKey": "<P-256
         * key>", "appId": "<session id>"}}. The answer carries the host's key and version; both ends derive the connection's key. A session that
         * already started also answers with the address and every view; one not made yet is made from the message
         * after it. Whether it was accepted: one refused for its version or its key was not carried out.
         */
        private boolean handshake(WebSocketConnection from, Map<String, Object> request) {
            var version = RemoteProtocol.versionOf(request.get("protocol"));
            if (version == null || !RemoteProtocol.SUPPORTED.contains(version)) {
                LOG.warn("WebSocket refused: unsupported protocol {} for session: {}", version,
                        RemoteAppSecurity.logName(this.appId));
                refuse(from, request);
                return false;
            }
            if (!this.appId.equals(RemoteProtocol.sessionIdOf(request))) {
                // a handshake again on the same socket proves its session again: the same one
                LOG.warn("WebSocket refused: a handshake of another session on the socket of {}",
                        RemoteAppSecurity.logName(this.appId));
                closeQuietly(from, RemoteProtocol.CLOSE_SESSION_INVALID, "reload_required");
                return false;
            }

            byte[] key;
            String serverKey;
            try {
                var peer = ChannelCrypto.decodePublicKey((String) request.get("clientKey"));
                var own = ChannelCrypto.newKeyPair();
                key = ChannelCrypto.deriveKey(own.getPrivate(), peer, this.appId);
                serverKey = ChannelCrypto.encodePublicKey(own.getPublic());
            } catch (IllegalArgumentException invalidKey) {
                LOG.warn("WebSocket refused: invalid client key for session: {}", RemoteAppSecurity.logName(this.appId));
                synchronized (this) {
                    // only the current connection's key goes: a connection a newer one replaced leaves the newer key
                    var app = this.isCurrent(from) ? registry.get(this.appId) : null;
                    if (app != null) {
                        // nothing more is ciphered with the key of the connection before
                        app.getDataSecurity()
                                .useKey(null);
                    }
                }
                closeQuietly(from, RemoteProtocol.CLOSE_SESSION_INVALID, "reload_required");
                return false;
            }

            RemoteApplication app;
            RemoteApplicationSupport.HandshakeAnswer accepted = null;
            String newSessionAnswer = null;
            synchronized (this) {
                // A connection a newer one replaced while this handshake was under way: its key and its socket stay
                // out — the newer connection's handshake agrees on its own
                if (!this.isCurrent(from)) {
                    return true;
                }
                this.channelKey = key;
                this.handshake = request;
                this.bootstrapDue = true;

                app = registry.get(this.appId);
                if (app != null && app.isReleased()) {
                    registry.remove(this.appId, app);
                    app = null;
                }
            }
            // The session's locks are taken out of the connection's: a write of the session that fails on a closed
            // socket closes it on the writing thread, and that close takes the connection's lock
            if (app != null) {
                accepted = app.getRemote()
                        .acceptHandshake(from, key, serverKey, request, () -> this.isCurrent(from));
                if (accepted == null) {
                    // let go of after the check: the session is forgotten, and made anew with the next message
                    registry.remove(this.appId, app);
                    app = null;
                } else if (accepted.superseded()) {
                    return true;
                }
            }
            if (app == null) {
                // no session yet: it starts with the next message, which brings what the client keeps
                var answer = new LinkedHashMap<String, Object>();
                answer.put("requestId", RemoteProtocol.isNewPage(request) ? RemoteProtocol.NEW_PAGE
                        : RemoteProtocol.answeredIdOf(request));
                answer.put("serverKey", serverKey);
                answer.put("protocol", RemoteProtocol.VERSION);
                newSessionAnswer = GSON.toJson(answer);
            }
            // out of the connection's lock: a takeover or a close of this connection does not wait for the answer
            if (accepted != null) {
                accepted.send();
            } else if (newSessionAnswer != null) {
                from.sendText(newSessionAnswer);
            }
            if (app != null) {
                registry.arrived(this.appId);
            }
            return true;
        }

        /** Whether the page that made the handshake is not new: it still holds the views of a session before. */
        private synchronized boolean pageHadViews() {
            return this.handshake != null && !RemoteProtocol.isNewPage(this.handshake);
        }

        /** Whether the message is the first after its connection's handshake: asked once. */
        private synchronized boolean takeBootstrap() {
            var due = this.bootstrapDue;
            this.bootstrapDue = false;
            return due;
        }

        /** Delivers a message to its session, made from it if it is the first; whether it was carried out. */
        private boolean deliver(WebSocketConnection from, Map<String, Object> request) throws Exception {
            var bootstrap = this.takeBootstrap();
            var existing = registry.get(this.appId);
            if (existing != null && existing.isReleased()) {
                // let go of while this connection was coming (it moved to another instance meanwhile): made anew
                registry.remove(this.appId, existing);
                existing = null;
            }
            RemoteApplication app;
            boolean attached = false;
            if (existing != null) {
                app = existing;
                // made meanwhile by another connection's message, after this connection's handshake found none: this
                // connection is attached now, and its answer draws the screen
                attached = this.attachIfNot(from, existing);
                if (bootstrap) {
                    // What the client stores, against the session's copy: a change written to a connection that
                    // was going away goes again on this one
                    app.getRemote()
                            .getClientStorage()
                            .reconcile(request.get("storage"));
                }
            } else {
                try {
                    app = this.make(from, request, bootstrap);
                } catch (CapacityExceededException full) {
                    throw full;
                } catch (Exception notMade) {
                    // any failure, a checked one rethrown as it was included: the client is told to try again
                    LOG.error("The session " + RemoteAppSecurity.logName(this.appId)
                            + " could not be made: the client reconnects to make it again", notMade);
                    closeQuietly(from, RemoteProtocol.CLOSE_SESSION_NOT_MADE, "session_not_made");
                    return false;
                }
            }
            app.extendLife();
            try {
                if (app != existing || attached) {
                    app.sendCreationResponse(request, this.pageHadViews());
                } else {
                    app.sendResponse(request);
                }
            } catch (SessionNotStarted notStarted) {
                // released: the client is told to make it again
                LOG.error("The session " + RemoteAppSecurity.logName(this.appId)
                        + " could not start: the client reconnects to make it again", notStarted);
                closeQuietly(from, RemoteProtocol.CLOSE_SESSION_NOT_MADE, "session_not_made");
                return false;
            } catch (Exception processingError) {
                if (isDisconnection(processingError)) {
                    LOG.debug("Session {}: the client dropped while it was answered",
                            RemoteAppSecurity.logName(this.appId));
                } else {
                    LOG.error("Error processing WebSocket message", processingError);
                    app.alertUnexpectedError(LOG, processingError.getMessage(), processingError);
                    return false;
                }
            }
            return true;
        }

        /**
         * Attaches this connection to {@code app} when it is not yet its, and draws every view whole on it, out of the
         * connection's lock (the session's locks are never taken inside it); whether it did.
         */
        private boolean attachIfNot(WebSocketConnection from, RemoteApplication app) {
            synchronized (this) {
                if (!this.isCurrent(from) || this.channelKey == null || app.getRemote()
                        .isAttachedTo(this.connection)) {
                    return false;
                }
                app.getRemote()
                        .attach(this.connection, this.channelKey);
            }
            app.getRemote()
                    .drawWholeOnAttach();
            return true;
        }

        /**
         * The session made from the message: with the connection's key, what the client keeps (when the message is the
         * first after the handshake; otherwise what it keeps comes with its next one) and the address it is at.
         */
        private RemoteApplication make(WebSocketConnection from, Map<String, Object> request, boolean bootstrap) {
            byte[] key;
            Map<String, Object> handshakeMessage;
            synchronized (this) {
                key = this.channelKey;
                handshakeMessage = this.handshake;
            }
            var creation = new HashMap<>(request);
            creation.put(RemoteDataSecurity.CHANNEL_KEY, key);
            if (handshakeMessage != null && handshakeMessage.get("path") instanceof String path) {
                creation.putIfAbsent(RemoteApplicationSupport.HANDSHAKE_PATH, path);
            }
            var app = registry.getOrCreate(this.appId, creation, from.clientIp());
            if (!bootstrap) {
                // made from a message with no storage: what the client holds comes with its next bootstrap
                app.getRemote()
                        .getClientStorage()
                        .markUnknown();
            }
            boolean attached = false;
            synchronized (this) {
                // A connection that took the session over while it was being made, and has no key yet, is attached by
                // its own handshake: nothing may go out on it before the handshake's answer
                if (this.isCurrent(from) && this.channelKey != null) {
                    app.getRemote()
                            .attach(this.connection, this.channelKey);
                    attached = true;
                } else if (!this.isCurrent(from) && !(app.keepsSessionWithoutConnection() && !registry.isImmediateRelease())) {
                    // the connection it was made for closed meanwhile: it waits for its client as one whose socket did
                    app.getRemote()
                            .shortenLife();
                }
            }
            if (attached) {
                // the session may have been made from another connection's message, drawn to no connection
                app.getRemote()
                        .drawWholeOnAttach();
            }
            return app;
        }

        void onClose(WebSocketConnection closing) {
            // Leaves the endpoints only while this is still the session's connection, in one step with the check: a
            // reconnection taking the endpoint over at the same time is either before it (and the close is ignored)
            // or after it (and gets an endpoint of its own)
            var closedActive = new boolean[1];
            endpoints.computeIfPresent(this.route, (id, current) -> {
                synchronized (this) {
                    if (current != this || !this.isCurrent(closing)) {
                        return current;
                    }
                    closedActive[0] = true;
                    this.connection = null;
                    this.channelKey = null;
                    this.handshake = null;
                    return null;
                }
            });
            if (!closedActive[0]) {
                LOG.debug("Ignoring close for superseded WebSocket session: {}", closing.id());
                return;
            }

            var app = registry.get(this.appId);
            if (app != null) {
                // the application lets go of this connection only: one a reconnection attached meanwhile stays. It may
                // hold none already — this connection closed before its handshake, after replacing the one attached —
                // and is released all the same: its client is gone
                app.getRemote()
                        .detach(closing);
                // a session that does not outlive its connection waits a moment for its client; the sweep releases it
                // then, only if no socket holds it, in one step with one attaching
                if (!(app.keepsSessionWithoutConnection() && !registry.isImmediateRelease())) {
                    app.getRemote()
                            .shortenLife();
                    LOG.debug("Session {} without a connection: released unless its client comes back",
                            RemoteAppSecurity.logName(this.appId));
                }
            }
            LOG.debug("WebSocket connection closed for session: {}", RemoteAppSecurity.logName(this.appId));
        }

    }

    /**
     * The message as the protocol defines it ({@link RemoteProtocol#malformed}); anything else is the client's mistake,
     * discarded with one line in the log — not a failure of this host, and nothing the user did.
     */
    private static Map<String, Object> parse(String route, String text) {
        Map<String, Object> request;
        try {
            request = GSON.fromJson(text, REQUEST_TYPE.getType());
        } catch (RuntimeException parseError) {
            return discarded(route, "not a JSON object: " + firstLine(parseError.getMessage()));
        }
        var why = RemoteProtocol.malformed(request);
        if (why != null) {
            return discarded(route, why);
        }
        return request;
    }

    private static Map<String, Object> discarded(String route, String why) {
        LOG.warn("Discarded a WebSocket message of session {}: {}", RemoteAppSecurity.logName(route), why);
        return null;
    }

    /**
     * The answer to a client this host cannot talk to — a handshake of a version it does not speak, or any message
     * before an accepted handshake: the versions it speaks. Then its socket is closed.
     */
    private static void refuse(WebSocketConnection to, Map<String, Object> request) {
        var answer = new LinkedHashMap<String, Object>();
        answer.put("requestId", RemoteProtocol.isHandshake(request) ? RemoteProtocol.answeredIdOf(request)
                : RemoteProtocol.requestIdOf(request.get("requestId")));
        answer.put("error", RemoteProtocol.UNSUPPORTED);
        answer.put("protocols", List.copyOf(RemoteProtocol.SUPPORTED));
        try {
            to.sendText(GSON.toJson(answer));
        } finally {
            closeQuietly(to, RemoteProtocol.CLOSE_UNSUPPORTED_PROTOCOL, "unsupported_protocol");
        }
    }

    private static void closeQuietly(WebSocketConnection connection, int code, String reason) {
        try {
            connection.close(code, reason);
        } catch (Exception e) {
            LOG.debug("Closing a connection with {}: {}", code, e.getMessage());
        }
    }

    private static String firstLine(String text) {
        if (text == null) {
            return "";
        }
        var end = text.indexOf('\n');
        var line = end < 0 ? text : text.substring(0, end);
        return line.length() > 200 ? line.substring(0, 200) + "…" : line;
    }
}
