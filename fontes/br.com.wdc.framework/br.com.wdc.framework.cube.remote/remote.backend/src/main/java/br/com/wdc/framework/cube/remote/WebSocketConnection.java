package br.com.wdc.framework.cube.remote;

/**
 * Where a session sends its messages: the client's WebSocket, given by the web server's routes
 * ({@code framework-cube-remote-backend-javalin} on Javalin).
 */
public interface WebSocketConnection {

    /** The connection's own id, which tells it from the one a reconnection replaces. */
    String id();

    /** Sends one message. */
    void sendText(String text);

    /**
     * Closes the socket with {@code code} (one of {@link RemoteProtocol}'s) and {@code reason}, if it is still open. The
     * client reads the code to know what to do next (reload, stop, reconnect).
     */
    void close(int code, String reason);

    /**
     * The client's address: the one a trusted proxy in front tells, or the connection's own; {@code null} when
     * unknown.
     */
    default String clientIp() {
        return null;
    }
}
