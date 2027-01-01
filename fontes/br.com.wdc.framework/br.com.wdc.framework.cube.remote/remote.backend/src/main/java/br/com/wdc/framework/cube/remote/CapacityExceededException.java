package br.com.wdc.framework.cube.remote;

/**
 * Thrown by {@link RemoteApplicationRegistry#getOrCreate} when the server has its most sessions alive
 * ({@code server.maxSessions} in {@code application.toml}), or the client's address has
 * ({@code server.sessionsPerAddress}).
 */
public final class CapacityExceededException extends RuntimeException {

    private static final long serialVersionUID = -7614024256856350620L;

    private CapacityExceededException(String message) {
        super(message);
    }

    /** The server has its most sessions alive. */
    public static CapacityExceededException server(int maxSessions) {
        return new CapacityExceededException("Server at capacity: maximum " + maxSessions + " sessions reached");
    }

    /** The client's address has its most sessions alive; the server may have room for others. */
    public static CapacityExceededException perAddress(String address, int maxSessions) {
        return new CapacityExceededException(
                "The address " + address + " has its most sessions alive: " + maxSessions);
    }
}
