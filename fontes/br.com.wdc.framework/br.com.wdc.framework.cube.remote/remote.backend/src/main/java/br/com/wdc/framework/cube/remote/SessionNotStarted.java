package br.com.wdc.framework.cube.remote;

/**
 * A session's first navigation failed: the session is released, and its socket closes with
 * {@link RemoteProtocol#CLOSE_SESSION_NOT_MADE}, so the page connects again to make it.
 */
public final class SessionNotStarted extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SessionNotStarted(Throwable cause) {
        super("The session's first navigation failed", cause);
    }
}
