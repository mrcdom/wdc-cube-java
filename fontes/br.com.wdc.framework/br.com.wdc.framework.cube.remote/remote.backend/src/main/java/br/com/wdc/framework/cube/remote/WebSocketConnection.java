package br.com.wdc.framework.cube.remote;

/**
 * Where a session sends its messages: the client's WebSocket, given by the web server's routes
 * ({@code framework-cube-remote-backend-javalin} on Javalin).
 */
public interface WebSocketConnection {

    /** The connection's own id, which tells it from the one a reconnection replaces. */
    String id();

    /**
     * Sends one message, whole, after any other being sent on the connection.
     *
     * @throws java.io.UncheckedIOException wrapping an {@link java.io.IOException}, when the socket is closed: the
     *             message did not go
     */
    void sendText(String text);

    /** Whether the socket is open: one that closed with no notice yet still counts as a connection until it says so. */
    default boolean isOpen() {
        return true;
    }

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
