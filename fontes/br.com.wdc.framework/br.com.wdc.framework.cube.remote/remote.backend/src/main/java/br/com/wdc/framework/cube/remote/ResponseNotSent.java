package br.com.wdc.framework.cube.remote;

import java.io.IOException;

/**
 * What {@link RemoteApplicationSupport} throws when an answer could not be written: whatever failed is its cause. It is
 * no failure of the socket by itself ({@link RemoteDispatcher#isDisconnection} tells it apart by its type, and looks at
 * its cause).
 */
final class ResponseNotSent extends IOException {

    private static final long serialVersionUID = 1L;

    ResponseNotSent(Throwable cause) {
        super("Sending response", cause);
    }
}
