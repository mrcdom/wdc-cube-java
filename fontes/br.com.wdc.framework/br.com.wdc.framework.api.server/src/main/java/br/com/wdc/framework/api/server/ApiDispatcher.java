package br.com.wdc.framework.api.server;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiErrorBody;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;

/**
 * Answers the requests to the API, with no web server of its own: the backend hands it each request under the API's
 * base and sends what it gives back. It has no rule of the application, and runs no action's {@code remote}.
 * <p>
 * For each request it finds the action by the route and the method — of two routes that match, the one with fewer
 * variable segments — makes a new action and fills its fields from the route, the query and the body, runs its
 * implementation through the {@link ApiInvoker} with the session of the {@code Authorization} header, and writes the
 * answer: JSON, the bytes themselves for an answer in bytes, nothing (204) for none. A failure goes as its status and
 * {@link ApiErrorBody}. A write that carries a {@value Api#REQUEST_ID_HEADER} is carried out once per call.
 */
public final class ApiDispatcher {

    private static final String JSON = "application/json";
    private static final String BEARER = "Bearer ";
    private static final Map<String, String> NO_STORE = Map.of("Cache-Control", "no-store");

    private final List<ActionModel> models;
    private final ApiInvoker invoker;
    private final IdempotentCalls idempotent = new IdempotentCalls();

    /** @param registry a registry that has started */
    public ApiDispatcher(ApiRegistry registry) {
        this.models = registry.models();
        this.invoker = registry.invoker();
    }

    /** Answers one request. */
    public ApiResponse dispatch(ApiRequest request) {
        try {
            var path = request.path() == null || request.path().isEmpty() ? "/" : request.path();
            ActionModel found = null;
            Map<String, String> variables = null;
            var routeMatched = false;
            for (var model : models) {
                var values = model.route().match(path);
                if (values == null) {
                    continue;
                }
                routeMatched = true;
                if (model.method().equalsIgnoreCase(request.method())
                        && (found == null || model.route().variables() < found.route().variables())) {
                    found = model;
                    variables = values;
                }
            }
            if (found == null) {
                throw new ApiException(routeMatched ? Api.Error.METHOD_NOT_ALLOWED : Api.Error.NOT_FOUND);
            }
            var model = found;
            var session = sessionOf(request);
            if (!model.isPublic() && session == ApiSession.ANONYMOUS) {
                // who is asking comes before what is asked
                throw new ApiException(Api.Error.SESSION_EXPIRED);
            }
            var action = actionOf(model, variables, request);

            var requestId = request.header().apply(Api.REQUEST_ID_HEADER);
            if (model.isWrite() && requestId != null && !requestId.isBlank()) {
                if (requestId.length() > IdempotentCalls.MAX_ID_LENGTH) {
                    throw invalid(Api.REQUEST_ID_HEADER + " is longer than " + IdempotentCalls.MAX_ID_LENGTH);
                }
                var authorization = request.header().apply("Authorization");
                var requester = authorization != null ? authorization : "address:" + request.clientAddress();
                var call = request.method() + " " + path + queryText(request.query());
                return idempotent.run(requester, requestId, call, () -> answer(model, action, session, request));
            }
            return answer(model, action, session, request);
        } catch (ApiException failure) {
            return failureOf(failure);
        }
    }

    private ApiResponse answer(ActionModel model, Object action, ApiSession session, ApiRequest request) {
        try {
            var answer = invoker.invoke(model, action, session, request.clientAddress());
            var headers = new LinkedHashMap<String, String>(answer.headers());
            headers.putAll(NO_STORE);
            headers.put(ApiTiming.SERVER_TIMING_HEADER, ApiTiming.serverTimingOf(answer.time()));
            var result = answer.body();
            if (result == null) {
                return new ApiResponse(204, null, new byte[0], headers);
            }
            if ((Object) model.answerCodec() == Codecs.BYTES) {
                return new ApiResponse(200, "application/octet-stream", (byte[]) result, headers);
            }
            var out = new JsonStreamWriter();
            model.answerCodec().write(out, result);
            return new ApiResponse(200, JSON, out.result().getBytes(StandardCharsets.UTF_8), headers);
        } catch (ApiException failure) {
            return failureOf(failure);
        }
    }

    private static ApiResponse failureOf(ApiException failure) {
        var out = new JsonStreamWriter();
        ApiErrorBody.CODEC.write(out, ApiErrorBody.of(failure));
        var seconds = failure.params().get("seconds");
        var headers = failure.error().status() == 429 && seconds != null
                ? Map.of("Cache-Control", "no-store", "Retry-After", seconds)
                : NO_STORE;
        return new ApiResponse(failure.error().status(), JSON, out.result().getBytes(StandardCharsets.UTF_8), headers);
    }

    private static ApiSession sessionOf(ApiRequest request) {
        var authorization = request.header().apply("Authorization");
        if (authorization == null || !authorization.startsWith(BEARER)) {
            return ApiSession.ANONYMOUS;
        }
        var token = authorization.substring(BEARER.length()).trim();
        return token.isEmpty() ? ApiSession.ANONYMOUS : ApiSession.bearer(token);
    }

    // :: The action from the request

    private static Object actionOf(ActionModel model, Map<String, String> variables, ApiRequest request) {
        Object action;
        try {
            var constructor = model.type().getDeclaredConstructor();
            constructor.setAccessible(true);
            action = constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot make " + model.type().getName(), e);
        }
        for (var variable : model.pathFields().entrySet()) {
            var text = URLDecoder.decode(variables.get(variable.getKey()), StandardCharsets.UTF_8);
            ActionRecorder.set(variable.getValue(), action, valueOf(variable.getValue(), List.of(text),
                    variable.getKey()));
        }
        var query = request.query() == null ? Map.<String, List<String>>of() : request.query();
        for (var param : model.queryFields().entrySet()) {
            var values = query.get(param.getKey());
            if (values != null && !values.isEmpty()) {
                ActionRecorder.set(param.getValue(), action, valueOf(param.getValue(), values, param.getKey()));
            }
        }
        if (model.bodyField() != null) {
            var body = request.body();
            if (body == null || body.length == 0) {
                throw invalid("The request has no body");
            }
            Object value;
            try {
                value = model.bodyCodec().read(new JsonStreamReader(new String(body, StandardCharsets.UTF_8)));
            } catch (RuntimeException e) {
                throw invalid("The body is not what the action takes: " + e.getMessage());
            }
            ActionRecorder.set(model.bodyField(), action, value);
        }
        return action;
    }

    private static Object valueOf(Field field, List<String> values, String name) {
        var type = field.getType();
        try {
            if (Collection.class.isAssignableFrom(type)) {
                var element = elementOf(field);
                Collection<Object> collection = Set.class.isAssignableFrom(type)
                        ? new LinkedHashSet<>()
                        : new ArrayList<>();
                for (var text : values) {
                    collection.add(scalarOf(element, text));
                }
                return Set.class.isAssignableFrom(type) ? Set.copyOf(collection) : List.copyOf(collection);
            }
            if (values.size() > 1) {
                throw invalid(name + " takes one value, and got " + values.size());
            }
            return scalarOf(type, values.get(0));
        } catch (ApiException failure) {
            throw failure;
        } catch (RuntimeException e) {
            throw invalid(name + " is not a " + type.getSimpleName());
        }
    }

    private static Class<?> elementOf(Field field) {
        if (field.getGenericType() instanceof ParameterizedType parameterized
                && parameterized.getActualTypeArguments()[0] instanceof Class<?> element) {
            return element;
        }
        return String.class;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Object scalarOf(Class<?> type, String text) {
        if (type == String.class) {
            return text;
        }
        if (type == Long.class || type == long.class) {
            return Long.valueOf(text.trim());
        }
        if (type == Integer.class || type == int.class) {
            return Integer.valueOf(text.trim());
        }
        if (type == Double.class || type == double.class) {
            return Double.valueOf(text.trim());
        }
        if (type == Boolean.class || type == boolean.class) {
            var trimmed = text.trim();
            if (!trimmed.equals("true") && !trimmed.equals("false")) {
                throw new IllegalArgumentException(text);
            }
            return Boolean.valueOf(trimmed);
        }
        if (type.isEnum()) {
            return Enum.valueOf((Class<? extends Enum>) type, text.trim());
        }
        throw new IllegalStateException("A route or query value cannot be a " + type.getName());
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
                                .append(e.getKey())
                                .append('=')
                                .append(v)));
        return sb.toString();
    }

    /** The actions it answers (for the backend's documentation and tests). */
    public List<ActionModel> models() {
        return Objects.requireNonNull(models);
    }

}
