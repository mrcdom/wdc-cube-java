package br.com.wdc.framework.api.server;

import java.util.Map;

/**
 * The answer of the {@link ApiDispatcher}, for the web server to send.
 *
 * @param status      the HTTP status
 * @param contentType the content type; {@code null} when there is no body
 * @param body        the body; empty when there is none
 * @param headers     the other headers to send
 */
public record ApiResponse(int status, String contentType, byte[] body, Map<String, String> headers) {
}
