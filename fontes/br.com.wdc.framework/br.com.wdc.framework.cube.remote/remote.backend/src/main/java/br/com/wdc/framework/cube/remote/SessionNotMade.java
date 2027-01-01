package br.com.wdc.framework.cube.remote;

/**
 * A session the factory made, whose setting up then failed: the registry releases it once it is out of the map's
 * computation, and throws {@link #getCause()} in its place.
 */
final class SessionNotMade extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient RemoteApplication app;

    SessionNotMade(RemoteApplication app, Throwable cause) {
        super(cause);
        this.app = app;
    }

    RemoteApplication app() {
        return app;
    }
}
