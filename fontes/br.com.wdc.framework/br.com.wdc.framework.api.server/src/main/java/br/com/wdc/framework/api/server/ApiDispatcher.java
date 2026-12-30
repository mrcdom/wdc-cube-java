package br.com.wdc.framework.api.server;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiErrorBody;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;
import br.com.wdc.framework.domain.security.SecurityContext;

/**
 * Answers the requests to the API, with no web server of its own: the backend hands it each request under the API's
 * base and sends what it gives back. It has no rule of the application.
 * <p>
 * For each request it finds the action's contract by the route and the method — of two routes that match, the one
 * with fewer variable segments —, resolves the user of the {@code Authorization} header, reads the action out of the
 * route, the query and the body through the contract, runs its implementation through the {@link ApiInvoker}, and
 * writes the answer: JSON, the bytes themselves for an answer in bytes, nothing (204) for none. A failure goes as its
 * status and {@link ApiErrorBody}.
 * <p>
 * A write that carries a {@value Api#REQUEST_ID_HEADER} is carried out once per call: its answer is kept for the user
 * who made it and the client that names itself in {@value Api#CLIENT_ID_HEADER}, or, for a write made without a user
 * (a sign-in challenge), for that client and that very body; never for an address. A copy that comes while the first
 * still runs waits for it, and is answered {@link Api.Error#IN_PROGRESS} past the wait. A write that names no client
 * and no user, and one whose contract {@linkplain ActionContract#keepsAnswer() keeps no answer} (one that gives
 * credentials), is carried out each time. A write that failed is not kept, and the answer is encoded after the
 * implementation's transaction committed.
 */
public final class ApiDispatcher {

    private static final String JSON = "application/json";
    private static final String BEARER = "Bearer ";
    private static final Map<String, String> NO_STORE = Map.of("Cache-Control", "no-store");

    private final List<Route> routes;
    private final ApiInvoker invoker;
    private final IdempotentWrites idempotent;
    /** The tasks of the actions that report; {@code null}: each answers when it is done. */
    private final ApiTasks tasks;

    /** A contract with its route, read once. */
    private record Route(ActionContract<?, ?, ?> contract, RoutePattern pattern) {
    }

    /**
     * A dispatcher without tasks: an action that reports how far it got answers when it is done, whatever the request
     * prefers.
     *
     * @param registry a registry that has started ({@link ApiRegistry#requireExactly})
     */
    public ApiDispatcher(ApiRegistry registry) {
        this(registry, new IdempotentWrites(), null);
    }

    /**
     * @param registry a registry that has started ({@link ApiRegistry#requireExactly})
     * @param tasks    where an action that reports runs when the request prefers a task ({@value Api#PREFER_HEADER}:
     *                 {@value Api#RESPOND_ASYNC}), and where its client follows it ({@value Api#TASKS_ROUTE})
     */
    public ApiDispatcher(ApiRegistry registry, ApiTasks tasks) {
        this(registry, new IdempotentWrites(), Objects.requireNonNull(tasks, "tasks"));
    }

    /** @param idempotent the answers kept; a test passes one with a short wait */
    ApiDispatcher(ApiRegistry registry, IdempotentWrites idempotent) {
        this(registry, idempotent, null);
    }

    ApiDispatcher(ApiRegistry registry, IdempotentWrites idempotent, ApiTasks tasks) {
        this.idempotent = idempotent;
        this.tasks = tasks;
        this.invoker = registry.invoker();
        var found = new ArrayList<Route>();
        for (var contract : registry.contracts()) {
            found.add(new Route(contract, new RoutePattern(contract.route())));
        }
        this.routes = List.copyOf(found);
    }

    /** Answers one request. */
    public ApiResponse dispatch(ApiRequest request) {
        try {
            var path = request.path() == null || request.path().isEmpty() ? "/" : request.path();
            if (path.startsWith(Api.TASKS_ROUTE + "/")) {
                return followTask(request, path.substring(Api.TASKS_ROUTE.length() + 1));
            }
            Route found = null;
            Map<String, String> variables = null;
            var allowed = new TreeSet<String>();
            for (var route : routes) {
                var values = route.pattern().match(path);
                if (values == null) {
                    continue;
                }
                allowed.add(route.contract().method().name());
                if (route.contract().method().name().equalsIgnoreCase(request.method())
                        && (found == null || route.pattern().variables() < found.pattern().variables())) {
                    found = route;
                    variables = values;
                }
            }
            if (found == null && !allowed.isEmpty()) {
                // the methods the path has, as HTTP asks of a 405
                var refused = failureOf(new ApiException(Api.Error.METHOD_NOT_ALLOWED));
                var headers = new LinkedHashMap<String, String>(refused.headers());
                headers.put("Allow", String.join(", ", allowed));
                return new ApiResponse(refused.status(), refused.contentType(), refused.body(), headers);
            }
            if (found == null) {
                throw new ApiException(Api.Error.NOT_FOUND);
            }
            var contract = found.contract();

            // the request's id is read before anything else: one too long is refused before who is asking
            var requestId = request.header().apply(Api.REQUEST_ID_HEADER);
            if (contract.keepsAnswer() && requestId != null && requestId.length() > Api.CLIENT_ID_MAX_LENGTH) {
                throw invalid(Api.REQUEST_ID_HEADER + " is longer than " + Api.CLIENT_ID_MAX_LENGTH);
            }

            // who is asking comes before what is asked; a public action has no user, whatever token comes with it
            var token = contract.isPublic() ? null : tokenOf(request);
            if (token == null && !contract.isPublic()) {
                throw new ApiException(Api.Error.SESSION_EXPIRED);
            }
            var caller = invoker.callerOf(token);
            if (caller == null && !contract.isPublic()) {
                throw new ApiException(Api.Error.SESSION_EXPIRED);
            }
            var action = actionOf(contract, requestOf(variables, request));

            if (contract.keepsAnswer() && requestId != null && !requestId.isBlank()) {
                var owner = ownerOf(caller, request);
                if (owner != null) {
                    var call = request.method() + " " + path + queryText(request.query());
                    if (!isSignedIn(caller)) {
                        // the owner is then only what the client says it is: the answer kept goes back only to a copy
                        // of the same request, never to another client that chose the same ids
                        call += "\nbody:" + IdempotentWrites.sha256(request.body() == null ? new byte[0]
                                : request.body());
                    }
                    return idempotent.run(owner, requestId, call, () -> respond(contract, action, caller, request));
                }
            }
            return respond(contract, action, caller, request);
        } catch (ApiException failure) {
            return failureOf(failure);
        }
    }

    /**
     * The answer to an action's request: at once, as a task, when the action reports, the request prefers it and
     * someone owns it; else when the action is done.
     */
    private ApiResponse respond(ActionContract<?, ?, ?> contract, Object action, SecurityContext caller,
            ApiRequest request) {
        // read now: the request is not there once a task runs
        var told = new ClientLocale(request.header()
                .apply("Accept-Language"), request.header()
                        .apply(Api.TIME_ZONE_HEADER));
        var address = request.clientAddress();
        if (tasks != null && contract.progress() != null && prefersTask(request)) {
            var owner = ownerOf(caller, request);
            if (owner != null) {
                var user = isSignedIn(caller) ? "user:" + caller.userId() : owner;
                return tasks.start(owner, user, contract.isPublic(), contract.progress(),
                        progress -> answer(contract, action, caller, address, told, progress));
            }
        }
        return answer(contract, action, caller, address, told, ProgressSink.none());
    }

    /** Whether the request prefers a task ({@code Prefer: respond-async}, among others, RFC 7240). */
    private static boolean prefersTask(ApiRequest request) {
        var prefer = request.header().apply(Api.PREFER_HEADER);
        if (prefer == null) {
            return false;
        }
        for (var preference : prefer.split(",")) {
            var name = preference.split(";", 2)[0].trim();
            if (name.equalsIgnoreCase(Api.RESPOND_ASYNC)) {
                return true;
            }
        }
        return false;
    }

    /** {@code GET} or {@code DELETE} of {@code /tasks/<id>}, by its owner. */
    private ApiResponse followTask(ApiRequest request, String id) {
        if (tasks == null || id.isEmpty() || id.contains("/")) {
            throw new ApiException(Api.Error.NOT_FOUND);
        }
        var method = request.method() == null ? "" : request.method().toUpperCase(Locale.ROOT);
        if (!method.equals("GET") && !method.equals("DELETE")) {
            var refused = failureOf(new ApiException(Api.Error.METHOD_NOT_ALLOWED));
            var headers = new LinkedHashMap<String, String>(refused.headers());
            headers.put("Allow", "DELETE, GET");
            return new ApiResponse(refused.status(), refused.contentType(), refused.body(), headers);
        }
        // a public action's task is its client's, as at its start, whatever token comes; for another, a token that
        // no longer holds is refused as expired, so the client renews it and asks again
        SecurityContext caller = null;
        if (!tasks.isPublic(id)) {
            var token = tokenOf(request);
            caller = invoker.callerOf(token);
            if (token != null && caller == null) {
                throw new ApiException(Api.Error.SESSION_EXPIRED);
            }
        }
        var owner = ownerOf(caller, request);
        if (owner == null) {
            throw new ApiException(Api.Error.NOT_FOUND);
        }
        return method.equals("GET") ? tasks.follow(owner, id) : tasks.stop(owner, id);
    }

    /**
     * Whose kept answers a write goes with: the user's and the client's, signed in ({@code user:<id>/client:<id>}, or
     * {@code user:<id>} when the client does not name itself); else the client's that names itself
     * ({@code client:<id>}); {@code null} for neither. Never the address: clients behind one share it.
     */
    private static String ownerOf(SecurityContext caller, ApiRequest request) {
        var clientId = request.header().apply(Api.CLIENT_ID_HEADER);
        if (clientId != null && clientId.length() > Api.CLIENT_ID_MAX_LENGTH) {
            throw invalid(Api.CLIENT_ID_HEADER + " is longer than " + Api.CLIENT_ID_MAX_LENGTH);
        }
        var client = clientId == null || clientId.isBlank() ? null : "client:" + clientId.trim();
        if (isSignedIn(caller)) {
            return "user:" + caller.userId() + (client == null ? "" : "/" + client);
        }
        return client;
    }

    private static boolean isSignedIn(SecurityContext caller) {
        return caller != null && caller.userId() != null;
    }

    private ApiResponse answer(ActionContract<?, ?, ?> contract, Object action, SecurityContext caller,
            String address, ClientLocale told, ProgressSink<Object> progress) {
        try {
            var answer = invoker.invoke(contract, action, caller, address, told, progress);
            var headers = new LinkedHashMap<String, String>(answer.headers());
            headers.putAll(NO_STORE);
            headers.put(ApiTiming.SERVER_TIMING_HEADER, ApiTiming.serverTimingOf(answer.time()));
            var result = answer.body();
            if (result == null || contract.answer().isNone()) {
                return new ApiResponse(204, null, new byte[0], headers);
            }
            if (contract.answer().isBytes()) {
                return new ApiResponse(200, "application/octet-stream", (byte[]) result, headers);
            }
            @SuppressWarnings("unchecked")
            var codec = (br.com.wdc.framework.api.JsonCodec<Object>) contract.answer().codec();
            var out = new JsonStreamWriter();
            codec.write(out, result);
            return new ApiResponse(200, JSON, out.result().getBytes(StandardCharsets.UTF_8), headers);
        } catch (ApiException failure) {
            return failureOf(failure);
        }
    }

    static ApiResponse failureOf(ApiException failure) {
        var out = new JsonStreamWriter();
        ApiErrorBody.CODEC.write(out, ApiErrorBody.of(failure));
        var seconds = failure.params().get("seconds");
        var headers = failure.error().status() == 429 && seconds != null
                ? Map.of("Cache-Control", "no-store", "Retry-After", seconds)
                : NO_STORE;
        return new ApiResponse(failure.error().status(), JSON, out.result().getBytes(StandardCharsets.UTF_8), headers);
    }

    private static String tokenOf(ApiRequest request) {
        var authorization = request.header().apply("Authorization");
        // the scheme is case-insensitive (RFC 9110 §11.1)
        if (authorization == null || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return null;
        }
        var token = authorization.substring(BEARER.length()).trim();
        return token.isEmpty() ? null : token;
    }

    /** The action of the request; a contract that fails on what it got refuses it as invalid. */
    private static Object actionOf(ActionContract<?, ?, ?> contract, ActionRequest received) {
        try {
            return contract.actionOf(received);
        } catch (ApiException refused) {
            throw refused;
        } catch (RuntimeException unreadable) {
            throw invalid("The request is not what " + contract.actionName() + " takes: " + unreadable.getMessage());
        }
    }

    /** The request as the contract reads it: the route's values decoded, the query, the body as JSON. */
    private static ActionRequest requestOf(Map<String, String> variables, ApiRequest request) {
        var received = new ActionRequest();
        for (var variable : variables.entrySet()) {
            String value;
            try {
                value = URLDecoder.decode(variable.getValue(), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException malformed) {
                throw invalid(variable.getKey() + " is not well encoded");
            }
            received.pathValue(variable.getKey(), value);
        }
        if (request.query() != null) {
            for (var param : request.query().entrySet()) {
                for (var value : param.getValue()) {
                    received.queryValue(param.getKey(), value);
                }
            }
        }
        var body = request.body();
        if (body != null && body.length > 0) {
            received.bodyJson(new String(body, StandardCharsets.UTF_8));
        }
        return received;
    }

    private static ApiException invalid(String why) {
        return new ApiException(Api.Error.INVALID_INPUT, why, Map.of());
    }

    private static String queryText(Map<String, List<String>> query) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        var sb = new StringBuilder();
        query.entrySet()
                .stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> e.getValue()
                        .forEach(v -> sb.append(sb.length() == 0 ? '?' : '&')
                                .append(encoded(e.getKey()))
                                .append('=')
                                .append(encoded(v))));
        return sb.toString();
    }

    /** A name or value as the query writes it: a separator inside it is never taken for one. */
    private static String encoded(String text) {
        return text == null ? "" : URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    /** The contracts it answers (for the backend's documentation and tests). */
    public List<ActionContract<?, ?, ?>> contracts() {
        return routes.stream()
                .<ActionContract<?, ?, ?>>map(Route::contract)
                .toList();
    }

}
