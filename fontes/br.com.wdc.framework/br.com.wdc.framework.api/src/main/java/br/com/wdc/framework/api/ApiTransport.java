package br.com.wdc.framework.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What sends one HTTP request of an {@link HttpActionRunner}: the JVM's {@link JdkApiTransport}, the browser's on
 * TeaVM. It knows nothing of sessions: {@link SessionTransport} adds the credentials.
 */
public interface ApiTransport {

    /**
     * Sends a request and waits for its answer.
     *
     * @param method  {@code GET}, {@code POST}, {@code PUT}, {@code PATCH} or {@code DELETE}
     * @param path    the path and the query string, relative to the API's base ({@code /products/7?x=1})
     * @param headers the headers to send
     * @param body    the body, JSON in UTF-8; {@code null} for none
     * @return the answer
     * @throws java.io.UncheckedIOException when the server could not be reached
     */
    Response send(String method, String path, Map<String, String> headers, byte[] body);

    /** A new random id, unguessable and unique across clients: what names a call, or a client. */
    default String newId() {
        return java.util.UUID.randomUUID().toString();
    }

    /**
     * The answer to a request.
     *
     * @param status      the HTTP status
     * @param contentType the content type, without parameters; {@code null} when there is no body
     * @param body        the body; empty when there is none
     * @param headers     the headers, one value each; kept by lower-case name
     */
    record Response(int status, String contentType, byte[] body, Map<String, String> headers) {

        public Response {
            var named = new LinkedHashMap<String, String>();
            if (headers != null) {
                headers.forEach((name, value) -> named.putIfAbsent(name.toLowerCase(Locale.ROOT), value));
            }
            headers = Collections.unmodifiableMap(named);
        }

        /** An answer with no headers but its content type. */
        public Response(int status, String contentType, byte[] body) {
            this(status, contentType, body, Map.of());
        }
    }

}
