package br.com.wdc.framework.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The {@link ApiTransport} of the JVM, over {@link HttpClient}, in HTTP/1.1. An answer that does not start in 30 seconds,
 * or does not end in 5 minutes, is a failure.
 */
public class JdkApiTransport implements ApiTransport {

    /** To connect, and for the answer to start. */
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private static final Duration WHOLE_ANSWER = Duration.ofMinutes(5);

    private final String base;
    private final HttpClient client;
    private final Duration wholeAnswer;

    /** @param base the API's base, as in {@code http://localhost:8080/api} */
    public JdkApiTransport(URI base) {
        this(base, WHOLE_ANSWER);
    }

    JdkApiTransport(URI base, Duration wholeAnswer) {
        var text = Objects.requireNonNull(base, "base").toString();
        this.base = text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
        this.wholeAnswer = wholeAnswer;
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
            var response = answerOf(request.build());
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

    /** The answer, once it came whole. The request's own timeout stops counting when the headers come. */
    private HttpResponse<byte[]> answerOf(HttpRequest request) throws IOException, InterruptedException {
        var answer = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            return answer.get(wholeAnswer.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new HttpTimeoutException("The answer did not end in " + wholeAnswer.toSeconds() + " s");
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IOException failed ? failed : new IOException(e.getCause());
        } finally {
            // closes the connection of an answer no one waits for any more; nothing once it came
            answer.cancel(true);
        }
    }

}
