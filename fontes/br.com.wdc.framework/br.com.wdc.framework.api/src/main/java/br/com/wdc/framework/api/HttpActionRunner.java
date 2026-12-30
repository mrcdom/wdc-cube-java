package br.com.wdc.framework.api;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;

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
 * <p>
 * An action that reports how far it got, run with {@link #run(ApiAction.Reporting, ProgressSink)} and a sink someone
 * listens to ({@link ProgressSink#listens()}), asks for a task ({@value Api#PREFER_HEADER}: {@value Api#RESPOND_ASYNC})
 * and follows it at the address the answer gives ({@code Location}): it looks first after {@link #FIRST_LOOK}, then
 * every {@link #pollInterval()} ({@code GET} under {@value Api#TASKS_ROUTE}), hands each new report to the sink, and
 * once the task is done makes the {@code Outcome} of its answer as a call answered at once does. It sees the last report
 * each time it looks: reports made between two looks are merged, and those made just before the task is done come with
 * no look, since its answer comes instead. A look refused for a while ({@code 429}, {@code 503}) is asked again after
 * the {@code Retry-After} it gives, up to {@link #RETRIES} times in a row. When the sink is no longer wanted it throws
 * a {@link CancellationException}; whenever it stops without the task's answer, it tells the server ({@code DELETE}).
 */
public final class HttpActionRunner implements ActionRunner {

    /** How long a runner waits between two looks at a task, unless made with another ({@link #pollingEvery}). */
    public static final Duration POLL_INTERVAL = Duration.ofMillis(250);

    /** How long it waits before its first look at a task. */
    public static final Duration FIRST_LOOK = Duration.ofMillis(50);

    /** How many looks in a row refused for a while it asks again. */
    public static final int RETRIES = 5;

    /** The longest {@code Retry-After} it waits. */
    private static final Duration LONGEST_RETRY = Duration.ofSeconds(30);

    private final ActionTransport transport;
    private final Duration pollInterval;

    public HttpActionRunner(ActionTransport transport) {
        this(transport, POLL_INTERVAL);
    }

    private HttpActionRunner(ActionTransport transport, Duration pollInterval) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.pollInterval = Objects.requireNonNull(pollInterval, "pollInterval");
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

    /** A runner over the same transport that looks at a task every {@code interval}. */
    public HttpActionRunner pollingEvery(Duration interval) {
        return new HttpActionRunner(transport, interval);
    }

    /** How long it waits between two looks at a task. */
    public Duration pollInterval() {
        return pollInterval;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <O> O run(ApiAction<O> action) {
        var contract = (ActionContract<ApiAction<O>, Object, O>) action.contract();
        contract.validate();
        var started = System.nanoTime();
        var response = transport.send(callOf(contract, action, false));
        return outcomeOf(contract, response, started);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <O, P> O run(ApiAction.Reporting<O, P> action, ProgressSink<? super P> progress) {
        Objects.requireNonNull(progress, "progress");
        var contract = (ActionContract<ApiAction<O>, Object, O>) action.contract();
        contract.validate();
        if (contract.progress() == null || !progress.listens()) {
            return run(action);
        }
        var reports = (ActionProgress<P>) contract.progress();
        var started = System.nanoTime();
        var response = transport.send(callOf(contract, action, true));
        if (response.status() != 202) {
            return outcomeOf(contract, response, started);
        }
        var task = taskOf(contract, reports, response);
        var where = locationOf(response, task.id());
        var answered = false;
        try {
            String lastReport = null;
            var wait = FIRST_LOOK;
            var refused = 0;
            while (true) {
                if (task != null && task.progress() != null) {
                    // the task tells its last report each time: a report that did not change is not handed again
                    var out = new JsonStreamWriter();
                    reports.codec().write(out, task.progress());
                    if (!out.result().equals(lastReport)) {
                        lastReport = out.result();
                        progress.report(task.progress());
                    }
                }
                stopUnlessWanted(contract, progress);
                pause(wait);
                stopUnlessWanted(contract, progress);
                response = transport.send(new ActionCall(HttpMethod.GET, where, null, contract.isPublic(),
                        contract.answer().isBytes()));
                var status = response.status();
                if ((status == 429 || status == 503) && refused < RETRIES) {
                    refused++;
                    task = null;
                    wait = retryAfterOf(response);
                    continue;
                }
                if (status != 202) {
                    answered = status != 429 && status != 503;
                    break;
                }
                refused = 0;
                task = taskOf(contract, reports, response);
                wait = pollInterval;
            }
            return outcomeOf(contract, response, started);
        } finally {
            if (!answered) {
                forget(contract, where);
            }
        }
    }

    /**
     * Where the task is followed: the {@code Location} its answer gives, from where the tasks' route begins, since the
     * transport puts the server and the API's base in front of every call ({@code /shop/api/tasks/x} is followed as
     * {@code /tasks/x}); else its route.
     */
    private static String locationOf(ApiTransport.Response response, String id) {
        var location = headerOf(response, "Location");
        var route = location == null || !location.startsWith("/") ? -1 : location.indexOf(Api.TASKS_ROUTE + "/");
        return route >= 0 ? location.substring(route) : Api.TASKS_ROUTE + "/" + id;
    }

    /** How long a look refused for a while waits: its {@code Retry-After} in seconds, at most a while; else a poll. */
    private Duration retryAfterOf(ApiTransport.Response response) {
        var text = headerOf(response, "Retry-After");
        if (text != null) {
            try {
                var seconds = Long.parseLong(text.trim());
                if (seconds >= 0) {
                    var asked = Duration.ofSeconds(seconds);
                    return asked.compareTo(LONGEST_RETRY) > 0 ? LONGEST_RETRY : asked;
                }
            } catch (NumberFormatException notSeconds) {
                // a date, or no number: a poll's wait
            }
        }
        return pollInterval;
    }

    /** A header of the answer, its name in any case; {@code null} for none. */
    private static String headerOf(ApiTransport.Response response, String name) {
        if (response.headers() == null) {
            return null;
        }
        for (var header : response.headers()
                .entrySet()) {
            if (header.getKey() != null && header.getKey()
                    .equalsIgnoreCase(name)) {
                return header.getValue();
            }
        }
        return null;
    }

    /** Tells the server the task is no longer wanted; a server out of reach drops it once it is done. */
    private void forget(ActionContract<?, ?, ?> contract, String where) {
        try {
            transport.send(new ActionCall(HttpMethod.DELETE, where, null, contract.isPublic(), false));
        } catch (RuntimeException unreachable) {
            // the server drops the task once it is done: nothing else to do
        }
    }

    private static <O> ActionCall callOf(ActionContract<ApiAction<O>, Object, O> contract, ApiAction<O> action,
            boolean prefersTask) {
        var request = contract.requestOf(action);
        return new ActionCall(contract.method(), request.uri(contract.route()), request.bodyBytes(), contract.isPublic(),
                contract.answer().isBytes(), prefersTask);
    }

    private <O> O outcomeOf(ActionContract<ApiAction<O>, Object, O> contract, ApiTransport.Response response,
            long started) {
        var total = Duration.ofNanos(System.nanoTime() - started);
        if (response.status() < 200 || response.status() >= 300) {
            throw failureOf(contract, response);
        }
        var body = bodyOf(contract, response);
        var server = ApiTiming.serverOf(response.headers()
                .get(ApiTiming.SERVER_TIMING_HEADER.toLowerCase(Locale.ROOT)));
        return contract.outcomeOf(new ApiReply<>(body, new ApiTiming(server, total), response.headers()));
    }

    /** Stops once the sink no longer wants the answer. */
    private static void stopUnlessWanted(ActionContract<?, ?, ?> contract, ProgressSink<?> progress) {
        if (!progress.wanted()) {
            throw new CancellationException(contract + " (" + contract.actionName() + ") is no longer wanted");
        }
    }

    private static void pause(Duration wait) {
        try {
            Thread.sleep(wait.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException("Interrupted while following a task");
        }
    }

    /** A task as an answer of {@code 202} tells it: its id, and its last report ({@code null} for none yet). */
    private record Task<P>(String id, P progress) {
    }

    private static <P> Task<P> taskOf(ActionContract<?, ?, ?> contract, ActionProgress<P> reports,
            ApiTransport.Response response) {
        var bytes = response.body() == null ? new byte[0] : response.body();
        String id = null;
        P progress = null;
        try {
            var in = new JsonStreamReader(new String(bytes, StandardCharsets.UTF_8));
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "task" -> id = Codecs.STRING.read(in);
                    case "progress" -> progress = Codecs.isNull(in) ? null : reports.codec().read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
        } catch (RuntimeException notATask) {
            throw new IllegalStateException(contract + " (" + contract.actionName()
                    + ") answered 202 with what is not a task: " + notATask.getMessage(), notATask);
        }
        if (id == null || id.isBlank()) {
            throw new IllegalStateException(contract + " (" + contract.actionName() + ") answered 202 without a task");
        }
        return new Task<>(id, progress);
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
