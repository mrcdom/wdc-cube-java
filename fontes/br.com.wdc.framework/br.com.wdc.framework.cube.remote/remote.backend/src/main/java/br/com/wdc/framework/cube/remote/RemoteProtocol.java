package br.com.wdc.framework.cube.remote;

import java.util.List;
import java.util.Map;

/**
 * The remote protocol, version 3: the messages between the host and its clients (handshake, form data and events,
 * scopes, released views), as {@code conformance/README.md} of the remote framework specifies them, and its close
 * codes. It goes up only when the wire changes in a way an older side cannot read.
 * <p>
 * The client sends its version in the handshake ({@code "protocol": 3}, with its {@code clientKey} and the session id it
 * proves the session with, {@code appId}: the socket's path carries only the id's route); the host answers
 * with the version it speaks (with its {@code serverKey}). A handshake with a version the host does not speak — or with
 * none — and any message before an accepted handshake are answered with {@link #UNSUPPORTED} and the versions the host
 * speaks, and the socket is closed with {@link #CLOSE_UNSUPPORTED_PROTOCOL}. A message that is not one of the
 * protocol's ({@link #malformed}) is discarded.
 */
public final class RemoteProtocol {

    /** The version this host speaks. */
    public static final int VERSION = 3;

    /** The versions this host accepts in a handshake. */
    public static final List<Integer> SUPPORTED = List.of(VERSION);

    /** The {@code error} of the answer to a client whose version is not spoken here. */
    public static final String UNSUPPORTED = "unsupported-protocol";

    /**
     * A session the host does not accept (an id it did not make, or a handshake with a key it cannot read): the page
     * forgets its id and reloads once, to take a new one.
     */
    public static final int CLOSE_SESSION_INVALID = 4001;

    /** A client the host cannot talk to ({@link #UNSUPPORTED}, sent before it): the page is out of date. */
    public static final int CLOSE_UNSUPPORTED_PROTOCOL = 4002;

    /** The host holds as many sessions as it may: the client tries again later. */
    public static final int CLOSE_CAPACITY_EXCEEDED = 4003;

    /** Another socket took the session (a tab with the same id): this page stops. */
    public static final int CLOSE_SESSION_REPLACED = 4004;

    /**
     * The session could not be made (its first navigation failed): the client reconnects, as after any drop, with the
     * same id, and its next handshake makes the session again, with what it keeps.
     */
    public static final int CLOSE_SESSION_NOT_MADE = 1011;

    /** The largest request id: the largest integer every client represents exactly (a JavaScript number's). */
    public static final long MAX_REQUEST_ID = (1L << 53) - 1;

    /**
     * The {@code requestId} of the handshake of a page that saw no request answered. Such a page is a new one, which
     * counts its requests from the start, unless its handshake says otherwise ({@code "newPage": false}).
     */
    public static final long NEW_PAGE = -1L;

    private RemoteProtocol() {
    }

    /**
     * The id of a request: a whole number from 0 to {@link #MAX_REQUEST_ID}; anything else is no id ({@code null}).
     * Rounding it instead would take {@code 1e20} for the largest id there is, after which every request of the session
     * would be discarded as a repeat.
     */
    public static Long requestIdOf(Object value) {
        if (!(value instanceof Number number)) {
            return null;
        }
        double d = number.doubleValue();
        if (d < 0 || d > MAX_REQUEST_ID || d != Math.rint(d)) {
            return null;
        }
        return (long) d;
    }

    /** The version a handshake states: a whole number, or {@code null} when it states none this host could speak. */
    public static Integer versionOf(Object value) {
        if (!(value instanceof Number number)) {
            return null;
        }
        double d = number.doubleValue();
        if (d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
            return null;
        }
        return (int) d;
    }

    /**
     * The session id a handshake proves the session with ({@code "appId"}): the whole id, signature included, which no
     * path carries. {@code null} when it brings none.
     */
    public static String sessionIdOf(Map<String, Object> handshake) {
        return handshake.get("appId") instanceof String id && !id.isBlank() ? id : null;
    }

    /** The close of a socket the host does not take: one that sent no handshake in time ({@code 1008}). */
    public static final int CLOSE_POLICY_VIOLATION = 1008;

    /** Whether the message is a handshake: it carries the client's key. */
    public static boolean isHandshake(Map<String, Object> request) {
        return request.get("clientKey") instanceof String key && !key.isBlank();
    }

    /**
     * Whether a handshake is a new page's, which counts its requests from the start: as its {@code newPage} says, and
     * without one, when it saw no request answered ({@link #NEW_PAGE}).
     */
    public static boolean isNewPage(Map<String, Object> request) {
        if (request.get("newPage") instanceof Boolean newPage) {
            return newPage;
        }
        return request.get("requestId") instanceof Number n && n.doubleValue() == NEW_PAGE;
    }

    /** The id a handshake says the client saw answered: {@link #NEW_PAGE} when none. */
    public static long answeredIdOf(Map<String, Object> request) {
        var id = requestIdOf(request.get("requestId"));
        return id != null ? id : NEW_PAGE;
    }

    /**
     * Why {@code request} is not a message of the protocol, or {@code null} when it is one: a JSON object whose
     * {@code requestId} is an id ({@link #requestIdOf}; {@link #NEW_PAGE} in a handshake), whose {@code event} is a list
     * of strings, whose {@code newPage} is a boolean and whose {@code clientKey} is a string. Such a
     * message is the client's mistake: the host discards it with a line in the log.
     */
    public static String malformed(Map<String, Object> request) {
        if (request == null) {
            return "not a JSON object";
        }
        if (request.containsKey("clientKey") && !(request.get("clientKey") instanceof String)) {
            return "its clientKey is not a string";
        }
        if (request.containsKey("appId") && !(request.get("appId") instanceof String)) {
            return "its appId is not a string";
        }
        var id = request.get("requestId");
        var newPageId = isHandshake(request) && id instanceof Number n && n.doubleValue() == NEW_PAGE;
        if (!newPageId && requestIdOf(id) == null) {
            return "its requestId is not a whole number from 0 to 2^53-1";
        }
        var event = request.get("event");
        if (event != null && !(event instanceof List<?> items && items.stream().allMatch(String.class::isInstance))) {
            return "its event is not a list of strings";
        }
        if (request.containsKey("newPage") && !(request.get("newPage") instanceof Boolean)) {
            return "its newPage is not a boolean";
        }
        return null;
    }
}
