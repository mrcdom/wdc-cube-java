package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The handshake of remote protocol version {@value #PROTOCOL} as messages (docs/bridge-skeleton-protocol.md §6.1):
 * what the client sends first on every connection, and how it reads the host's answer.
 */
final class Handshake {

    /** The version of the remote protocol this bridge speaks. */
    static final int PROTOCOL = 3;

    /** The error the host answers a version it does not speak with. */
    static final String UNSUPPORTED_PROTOCOL = "unsupported-protocol";

    /** What the host's answer to the handshake means. */
    enum Answer {
        /** The host speaks this version and sent its key ({@link #serverKey}). */
        ACCEPTED,
        /** The host does not speak this version: the page is out of date. */
        REFUSED,
        /** Neither: not an answer to this handshake. */
        UNEXPECTED
    }

    private Handshake() {
    }

    /**
     * The first message of a connection: {@code {"requestId", "clientKey", "appId", "protocol": 3, "path",
     * "newPage"}}, nothing else.
     *
     * @param sessionId the whole session id, which proves the session: the socket's path carries only its route
     * @param lastAnswered the last request the page saw answered, {@code -1} when none
     * @param newPage whether no handshake of the page was answered yet: none of its requests went out
     * @param path the page's address (its hash, without {@code #})
     * @param clientKey the ephemeral P-256 public key, Base64 SubjectPublicKeyInfo
     */
    static Map<String, Object> hello(String sessionId, long lastAnswered, boolean newPage, String path,
            String clientKey) {
        var message = new LinkedHashMap<String, Object>();
        message.put("requestId", lastAnswered);
        message.put("clientKey", clientKey);
        message.put("appId", sessionId);
        message.put("protocol", PROTOCOL);
        message.put("path", path != null ? path : "");
        message.put("newPage", newPage);
        return message;
    }

    /** The route of a session id: its part before the dot, which a socket's path and a download's address carry. */
    static String routeOf(String sessionId) {
        var dot = sessionId.indexOf('.');
        return dot < 0 ? sessionId : sessionId.substring(0, dot);
    }

    /** Reads the host's answer to {@link #hello}. */
    static Answer read(Map<String, Object> message) {
        if (UNSUPPORTED_PROTOCOL.equals(message.get("error"))) {
            return Answer.REFUSED;
        }
        if (message.get("protocol") instanceof Number version && version.doubleValue() == PROTOCOL
                && serverKey(message) != null && message.get("requestId") instanceof Number) {
            return Answer.ACCEPTED;
        }
        return Answer.UNEXPECTED;
    }

    /** The last request the host says it ran ({@code requestId}), or {@code -1} when the message names none. */
    static long answeredRequestId(Map<String, Object> message) {
        return message.get("requestId") instanceof Number n ? n.longValue() : -1L;
    }

    /** The host's public key (Base64 SPKI) in an accepted answer, or {@code null}. */
    static String serverKey(Map<String, Object> message) {
        return message.get("serverKey") instanceof String key && !key.isEmpty() ? key : null;
    }
}
