package br.com.wdc.framework.api;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.serialization.JsonStreamReader;

/**
 * Runs actions over REST, through an {@link ActionTransport}: the action's route with its path and query values, the
 * body as JSON, the answer read with the action's codec and its {@code Outcome} made of the reply, with the server's
 * time ({@value ApiTiming#SERVER_TIMING_HEADER}) and the call's. It needs no reflection: it compiles to the browser.
 * <p>
 * A failure is thrown again as the {@link ApiException} of the item the action declares, or of {@link Api.Error}. Any
 * other failure is the server's mistake, or a mismatch between the two ends: a code the action does not declare, or a
 * failure without a code, is {@link Api.Error#INTERNAL}, with what came in its message, for the log; a gateway's answer
 * without a failure body (502, 503, 504) is {@link Api.Error#UNAVAILABLE}. A success without the body the action
 * declares, or with one that is not it, is an {@link IllegalStateException}.
 */
public final class HttpActionRunner implements ActionRunner {

    private final ActionTransport transport;

    public HttpActionRunner(ActionTransport transport) {
        this.transport = Objects.requireNonNull(transport, "transport");
    }

    /**
     * The runner of an application: each call through {@code http}, with the session's credentials and a client id of
     * its own, made here ({@link SessionTransport}).
     */
    public HttpActionRunner(ApiTransport http, ApiSession session) {
        this(new SessionTransport(http, session, http.newId()));
    }

    /** {@link #HttpActionRunner(ApiTransport, ApiSession)}, each call with the language and time zone {@code locale} gives. */
    public HttpActionRunner(ApiTransport http, ApiSession session, Supplier<ClientLocale> locale) {
        this(new SessionTransport(http, session, http.newId(), locale));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <O> O run(ApiAction<O> action) {
        var contract = (ActionContract<ApiAction<O>, Object, O>) action.contract();
        contract.validate();
        var request = contract.requestOf(action);
        var call = new ApiCall(contract.method(), request.uri(contract.route()), request.bodyBytes(),
                contract.isPublic(), contract.answer().isBytes());
        var started = System.nanoTime();
        var response = transport.send(call);
        var total = Duration.ofNanos(System.nanoTime() - started);
        if (response.status() < 200 || response.status() >= 300) {
            throw failureOf(contract, response);
        }
        var body = bodyOf(contract, response);
        var server = ApiTiming.serverOf(response.headers()
                .get(ApiTiming.SERVER_TIMING_HEADER.toLowerCase(Locale.ROOT)));
        return contract.outcomeOf(new ApiReply<>(body, new ApiTiming(server, total), response.headers()));
    }

    private static Object bodyOf(ActionContract<?, Object, ?> contract, ApiTransport.Response response) {
        var answer = contract.answer();
        var bytes = response.body() == null ? new byte[0] : response.body();
        if (answer.isBytes()) {
            return bytes;
        }
        if (answer.isNone()) {
            return null;
        }
        if (response.status() == 204 || bytes.length == 0) {
            if (!answer.isOptional()) {
                throw new IllegalStateException(contract + " (" + contract.actionName()
                        + ") answered no body, and its answer is not optional");
            }
            return null;
        }
        try {
            return answer.codec().read(new JsonStreamReader(new String(bytes, StandardCharsets.UTF_8)));
        } catch (RuntimeException notIt) {
            throw new IllegalStateException(contract + " (" + contract.actionName()
                    + ") answered a body that is not what it declares: " + notIt.getMessage(), notIt);
        }
    }

    private static RuntimeException failureOf(ActionContract<?, ?, ?> contract, ApiTransport.Response response) {
        var status = response.status();
        var failure = failureBodyOf(response);
        if (failure == null || failure.code() == null) {
            // no failure body (a proxy's, or a limit outside the action): the error of its status, when there is one
            for (var error : Api.Error.values()) {
                if (error.status() == status) {
                    return new ApiException(error, textOf(response, error),
                            paramsOf(error, new ApiErrorBody(error.code(), null, null), response));
                }
            }
            var error = status == 502 || status == 504 ? Api.Error.UNAVAILABLE : Api.Error.INTERNAL;
            return new ApiException(error, contract + " answered " + status + " without a failure body", Map.of());
        }
        var item = contract.error(failure.code());
        if (item == null) {
            return new ApiException(Api.Error.INTERNAL, contract + " answered " + failure.code()
                    + ", which the action does not declare: " + failure.message(), Map.of());
        }
        return new ApiException(item, failure.message(), paramsOf(item, failure, response));
    }

    /**
     * The failure's parameters; a refusal for too many requests whose body says no {@code seconds} takes them from
     * {@code Retry-After}, as a limit outside the action answers.
     */
    private static Map<String, String> paramsOf(ApiError item, ApiErrorBody failure, ApiTransport.Response response) {
        var params = failure.params() == null ? Map.<String, String>of() : failure.params();
        if (item != Api.Error.TOO_MANY_REQUESTS || params.containsKey("seconds") || response.headers() == null) {
            return params;
        }
        var retryAfter = response.headers()
                .get("retry-after");
        if (retryAfter == null || !retryAfter.trim()
                .matches("\\d{1,9}")) {
            return params;
        }
        var withSeconds = new LinkedHashMap<>(params);
        withSeconds.put("seconds", retryAfter.trim());
        return withSeconds;
    }

    /** What an answer without a failure body says, at most 200 characters; the error's own text when it says nothing. */
    private static String textOf(ApiTransport.Response response, Api.Error error) {
        var bytes = response.body();
        var text = bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8).strip();
        if (text.isEmpty()) {
            return error.message();
        }
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    /** The failure body of an answer; {@code null} when it has none. */
    static ApiErrorBody failureBodyOf(ApiTransport.Response response) {
        var bytes = response.body();
        if (!"application/json".equals(response.contentType()) || bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            return ApiErrorBody.CODEC.read(new JsonStreamReader(new String(bytes, StandardCharsets.UTF_8)));
        } catch (RuntimeException notAFailure) {
            return null;
        }
    }

}
