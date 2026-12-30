package br.com.wdc.framework.api;

/**
 * Sends a call of an {@link HttpActionRunner} to the server and gives back its answer. It owns the credentials: the
 * {@link SessionTransport} sends the session's token on a call that is not public, renews the token once when it is
 * refused, names the client and each write.
 */
@FunctionalInterface
public interface ActionTransport {

    /**
     * Sends the call and waits for its answer.
     *
     * @throws java.io.UncheckedIOException when the server could not be reached
     */
    ApiTransport.Response send(ActionCall call);

}
