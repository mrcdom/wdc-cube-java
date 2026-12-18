package br.com.wdc.framework.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** The {@link ApiTransport} of the JVM, over {@link HttpClient}, in HTTP/1.1. */
public class JdkApiTransport implements ApiTransport {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final String base;
    private final HttpClient client;

    /** @param base the API's base, as in {@code http://localhost:8080/api} */
    public JdkApiTransport(URI base) {
        var text = Objects.requireNonNull(base, "base").toString();
        this.base = text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(TIMEOUT)
                .build();
    }

    @Override
    public Response send(String method, String path, Map<String, String> headers, byte[] body) {
        var request = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(TIMEOUT)
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        headers.forEach(request::header);
        try {
            var response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            var contentType = response.headers().firstValue("Content-Type")
                    .map(type -> type.split(";", 2)[0].trim())
                    .orElse(null);
            var answered = new LinkedHashMap<String, String>();
            response.headers().map().forEach((name, values) -> {
                if (!values.isEmpty()) {
                    answered.put(name.toLowerCase(Locale.ROOT), values.get(0));
                }
            });
            return new Response(response.statusCode(), contentType, response.body(), answered);
        } catch (IOException e) {
            throw new UncheckedIOException(method + " " + path + " did not reach the server", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UncheckedIOException(new IOException("Interrupted: " + method + " " + path, e));
        }
    }

}
