package br.com.wdc.framework.api.server;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A request to the API, as the web server gives it to the {@link ApiDispatcher}.
 *
 * @param method        the HTTP method
 * @param path          the path relative to the API's base, still percent-encoded ({@code /products/7})
 * @param query         the query parameters, decoded, each with its values in order
 * @param header        the value of a header, by its name (any case); {@code null} when absent
 * @param body          the body; empty when there is none
 * @param clientAddress the address of whoever called
 */
public record ApiRequest(String method, String path, Map<String, List<String>> query,
        Function<String, String> header, byte[] body, String clientAddress) {
}
