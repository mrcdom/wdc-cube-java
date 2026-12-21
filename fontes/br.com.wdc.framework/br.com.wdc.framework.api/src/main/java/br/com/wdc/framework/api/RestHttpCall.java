package br.com.wdc.framework.api;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;

/**
 * The {@link HttpCall} that goes over REST, through an {@link ApiTransport}: what a program, or a presentation that
 * runs in the browser, puts in {@link HttpCall#BEAN}.
 * <p>
 * Each call carries the session's access token in {@code Authorization: Bearer}, and a write carries a new
 * {@value Api#REQUEST_ID_HEADER}, so the server carries it out once however many times it arrives. An access token
 * refused as expired is renewed once through the session, and the call made again. A failure is thrown again as the
 * {@link ApiException} of the item the action declared, or of {@link Api.Error}. Any other failure is the server's
 * mistake, or a mismatch between the client and the server: {@link Api.Error#INTERNAL}, with what came in its message,
 * for the log; a gateway's answer without a failure body (502, 503, 504) is {@link Api.Error#UNAVAILABLE}.
 */
public class RestHttpCall implements HttpCall {

    private final ApiTransport transport;

    public RestHttpCall(ApiTransport transport) {
        this.transport = Objects.requireNonNull(transport, "transport");
    }

    @Override
    public Request get(String route) {
        return new Call("GET", route);
    }

    @Override
    public Request post(String route) {
        return new Call("POST", route);
    }

    @Override
    public Request put(String route) {
        return new Call("PUT", route);
    }

    @Override
    public Request patch(String route) {
        return new Call("PATCH", route);
    }

    @Override
    public Request delete(String route) {
        return new Call("DELETE", route);
    }

    private final class Call implements Request {

        private final String method;
        private String path;
        private final List<String[]> query = new ArrayList<>();
        private byte[] body;
        private final List<ApiError> errors = new ArrayList<>();

        Call(String method, String route) {
            this.method = method;
            this.path = route;
        }

        @Override
        public Request path(String name, Object value) {
            var part = "{" + name + "}";
            if (!path.contains(part)) {
                throw new IllegalArgumentException("The route " + path + " has no " + part);
            }
            if (value == null) {
                throw new IllegalArgumentException("No value for " + part + " of " + path);
            }
            path = path.replace(part, encode(text(value)));
            return this;
        }

        @Override
        public Request query(String name, Object value) {
            if (value instanceof Collection<?> values) {
                for (var element : values) {
                    if (element != null) {
                        query.add(new String[] { name, text(element) });
                    }
                }
            } else if (value != null) {
                query.add(new String[] { name, text(value) });
            }
            return this;
        }

        @Override
        public <T> Request body(T value, JsonCodec<T> codec) {
            var out = new JsonStreamWriter();
            codec.write(out, value);
            body = out.result().getBytes(StandardCharsets.UTF_8);
            return this;
        }

        @Override
        public Request errors(ApiError... declared) {
            errors.addAll(List.of(declared));
            return this;
        }

        @Override
        public <R> ApiReply<R> call(ApiSession session, JsonCodec<R> answer) {
            Objects.requireNonNull(session, "session");
            var started = System.nanoTime();
            var headers = new LinkedHashMap<String, String>();
            headers.put("Accept", answer == Codecs.BYTES ? "application/octet-stream" : "application/json");
            if (body != null) {
                headers.put("Content-Type", "application/json");
            }
            if (!"GET".equals(method)) {
                headers.put(Api.REQUEST_ID_HEADER, transport.newId());
            }
            var target = path + queryString();

            var token = session.accessToken();
            var response = send(target, headers, token);
            if (response.status() == 401 && token != null && sessionExpired(response) && session.renew(token)) {
                response = send(target, headers, session.accessToken());
            }
            var body = answerOf(response, answer);
            var total = Duration.ofNanos(System.nanoTime() - started);
            var server = ApiTiming.serverOf(response.headers().get(ApiTiming.SERVER_TIMING_HEADER.toLowerCase(Locale.ROOT)));
            return new ApiReply<>(body, new ApiTiming(server, total), response.headers());
        }

        private boolean sessionExpired(ApiTransport.Response response) {
            var failure = failureBodyOf(response.contentType(), response.body() == null ? new byte[0] : response.body());
            return failure != null && Api.Error.SESSION_EXPIRED.code().equals(failure.code());
        }

        private ApiTransport.Response send(String target, Map<String, String> headers, String token) {
            var sent = new LinkedHashMap<>(headers);
            if (token != null) {
                sent.put("Authorization", "Bearer " + token);
            }
            return transport.send(method, target, sent, body);
        }

        @SuppressWarnings("unchecked")
        private <R> R answerOf(ApiTransport.Response response, JsonCodec<R> answer) {
            var status = response.status();
            var bytes = response.body() == null ? new byte[0] : response.body();
            if (status >= 200 && status < 300) {
                if (answer == Codecs.BYTES) {
                    return status == 204 ? null : (R) bytes;
                }
                if (bytes.length == 0 || answer == Codecs.VOID) {
                    return null;
                }
                return answer.read(new JsonStreamReader(new String(bytes, StandardCharsets.UTF_8)));
            }
            throw failureOf(status, response.contentType(), bytes);
        }

        private RuntimeException failureOf(int status, String contentType, byte[] bytes) {
            var failure = failureBodyOf(contentType, bytes);
            if (failure == null || failure.code() == null) {
                var error = status == 502 || status == 503 || status == 504 ? Api.Error.UNAVAILABLE : Api.Error.INTERNAL;
                return new ApiException(error, method + " " + path + " answered " + status + " without a failure body",
                        Map.of());
            }
            var item = itemOf(failure.code());
            if (item == null) {
                return new ApiException(Api.Error.INTERNAL, method + " " + path + " answered " + failure.code()
                        + ", which the action does not declare: " + failure.message(), Map.of());
            }
            return new ApiException(item, failure.message(), failure.params());
        }

        private static ApiErrorBody failureBodyOf(String contentType, byte[] bytes) {
            if (!"application/json".equals(contentType) || bytes.length == 0) {
                return null;
            }
            try {
                return ApiErrorBody.CODEC.read(new JsonStreamReader(new String(bytes, StandardCharsets.UTF_8)));
            } catch (RuntimeException notAFailure) {
                return null;
            }
        }

        private ApiError itemOf(String code) {
            for (var item : errors) {
                if (item.code().equals(code)) {
                    return item;
                }
            }
            for (var item : Api.Error.values()) {
                if (item.code().equals(code)) {
                    return item;
                }
            }
            return null;
        }

        private String queryString() {
            if (query.isEmpty()) {
                return "";
            }
            var sb = new StringBuilder();
            for (var param : query) {
                sb.append(sb.length() == 0 ? '?' : '&').append(encode(param[0])).append('=').append(encode(param[1]));
            }
            return sb.toString();
        }
    }

    private static String text(Object value) {
        return value instanceof Enum<?> item ? item.name() : String.valueOf(value);
    }

    /** Percent-encodes a value for a path segment or a query parameter (RFC 3986 unreserved characters stay). */
    static String encode(String value) {
        var sb = new StringBuilder();
        for (var b : value.getBytes(StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xFF);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '.'
                    || c == '_' || c == '~') {
                sb.append(c);
            } else {
                sb.append('%').append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return sb.toString();
    }

}
