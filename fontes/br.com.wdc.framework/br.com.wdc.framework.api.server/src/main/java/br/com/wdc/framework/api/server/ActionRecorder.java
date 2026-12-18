package br.com.wdc.framework.api.server;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.Public;

/**
 * Learns how an action is called over REST by running its {@code remote} against an {@link HttpCall} that records,
 * with a value of its own in each field of the action: a value that reaches the route, the query or the body tells
 * which field it came from.
 * <p>
 * An action is a class with a no-argument constructor, a static {@code RUN} ({@code AtomicReference<ApiRun>}) and a
 * public {@code run(ApiSession)}. Its {@code remote} makes exactly one call, names each route variable and query
 * parameter after the field it sends, and sends at most one field as the body. Anything else is refused here, when the
 * server starts.
 */
public final class ActionRecorder {

    private ActionRecorder() {
        // prevent instantiation
    }

    /** The {@code RUN} of an action class. */
    @SuppressWarnings("unchecked")
    public static AtomicReference<ApiRun<Object, Object>> runOf(Class<?> type) {
        try {
            var field = type.getField("RUN");
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != AtomicReference.class) {
                throw new IllegalArgumentException(type.getName() + ".RUN is not a static AtomicReference");
            }
            return (AtomicReference<ApiRun<Object, Object>>) field.get(null);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new IllegalArgumentException(type.getName() + " has no public static RUN", e);
        }
    }

    /**
     * Records the action.
     *
     * @param type   the class of the action
     * @param remote what {@code RUN} held before any binding: its call over REST
     */
    @SuppressWarnings("unchecked")
    public static ActionModel record(Class<?> type, ApiRun<Object, Object> remote) {
        Objects.requireNonNull(remote, () -> type.getName() + ".RUN holds nothing");
        var run = runMethodOf(type);
        var action = newInstance(type);
        var samples = new LinkedHashMap<Field, Object>();
        var counter = new int[] { 0 };
        for (var field : fieldsOf(type)) {
            var sample = sampleOf(field.getType(), counter);
            samples.put(field, sample);
            set(field, action, sample);
        }

        var recording = new Recording();
        var session = ApiSession.bearer("recording");
        HttpCall.using(recording, () -> remote.run(action, session));

        var call = recording.single(type);
        if (call.session != session) {
            throw refused(type, "its remote does not call with the session its run got");
        }

        var route = new RoutePattern(call.route);
        var pathFields = new LinkedHashMap<String, Field>();
        for (var param : call.path.entrySet()) {
            pathFields.put(param.getKey(), fieldOf(type, samples, param.getKey(), param.getValue(), "route variable"));
        }
        if (!pathFields.keySet().equals(new LinkedHashSet<>(route.variableNames()))) {
            throw refused(type, "the route " + call.route + " has variables " + route.variableNames()
                    + ", and the remote fills " + pathFields.keySet());
        }
        var queryFields = new LinkedHashMap<String, Field>();
        for (var param : call.query.entrySet()) {
            queryFields.put(param.getKey(), fieldOf(type, samples, param.getKey(), param.getValue(), "query parameter"));
        }

        Field bodyField = null;
        if (call.bodySet) {
            if ("GET".equals(call.method)) {
                throw refused(type, "a GET has no body");
            }
            for (var sample : samples.entrySet()) {
                if (sample.getValue() != null && sample.getValue() == call.body) {
                    bodyField = sample.getKey();
                }
            }
            if (bodyField == null) {
                throw refused(type, "its body is not one of its fields (a field whose value cannot be made up: "
                        + "give its type a no-argument constructor, or make it a record)");
            }
        }

        return new ActionModel(type, run, remote, call.method, route, Collections.unmodifiableMap(pathFields),
                Collections.unmodifiableMap(queryFields),
                bodyField, (JsonCodec<Object>) call.bodyCodec, (JsonCodec<Object>) call.answer, List.copyOf(call.errors),
                run.isAnnotationPresent(Public.class));
    }

    private static Method runMethodOf(Class<?> type) {
        Method run;
        try {
            run = type.getMethod("run", ApiSession.class);
        } catch (NoSuchMethodException e) {
            throw refused(type, "it has no public run(ApiSession)");
        }
        var outcome = run.getReturnType();
        var components = outcome.isRecord() ? outcome.getRecordComponents() : new RecordComponent[0];
        var timed = false;
        for (var component : components) {
            timed |= component.getType() == ApiTiming.class;
        }
        if (!timed) {
            throw refused(type, "its run(ApiSession) does not answer an Outcome: a record whose first component is "
                    + "the answer's body (none for an answer without one) and which holds the call's ApiTiming");
        }
        return run;
    }

    private static Object newInstance(Class<?> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw refused(type, "it has no constructor without arguments");
        }
    }

    /** The fields of the action's request: its own and those of its superclasses, but not the static ones. */
    public static List<Field> fieldsOf(Class<?> type) {
        var fields = new ArrayList<Field>();
        for (var c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (var field : c.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                    field.setAccessible(true);
                    fields.add(field);
                }
            }
        }
        return fields;
    }

    private static Field fieldOf(Class<?> type, Map<Field, Object> samples, String name, Object value, String what) {
        for (var sample : samples.entrySet()) {
            if (sample.getKey().getName().equals(name)) {
                if (!Objects.equals(sample.getValue(), value)) {
                    throw refused(type, "the " + what + " " + name + " does not send the field " + name);
                }
                return sample.getKey();
            }
        }
        throw refused(type, "the " + what + " " + name + " is not named after a field");
    }

    static void set(Field field, Object target, Object value) {
        try {
            field.set(target, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot set " + field, e);
        }
    }

    /** A value of the type, its own (distinct from the others made here), or {@code null} when none can be made. */
    private static Object sampleOf(Class<?> type, int[] counter) {
        var n = 1000 + ++counter[0];
        if (type == String.class) {
            return "sample" + n;
        }
        if (type == Long.class || type == long.class) {
            return (long) n;
        }
        if (type == Integer.class || type == int.class) {
            return n;
        }
        if (type == Double.class || type == double.class) {
            return n + 0.5;
        }
        if (type == Boolean.class || type == boolean.class) {
            return Boolean.TRUE;
        }
        if (type.isEnum()) {
            var items = type.getEnumConstants();
            return items.length == 0 ? null : items[0];
        }
        if (type == byte[].class) {
            return new byte[] { 1 };
        }
        if (Set.class.isAssignableFrom(type)) {
            return new LinkedHashSet<>();
        }
        if (Collection.class.isAssignableFrom(type)) {
            return new ArrayList<>();
        }
        if (Map.class.isAssignableFrom(type)) {
            return new LinkedHashMap<>();
        }
        if (type.isRecord()) {
            return recordOf(type);
        }
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Object recordOf(Class<?> type) {
        try {
            var components = type.getRecordComponents();
            var types = new Class<?>[components.length];
            var args = new Object[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                args[i] = defaultOf(components[i]);
            }
            var constructor = type.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(args);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Object defaultOf(RecordComponent component) {
        var type = component.getType();
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == double.class) {
            return 0.0;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        return 0;
    }

    private static IllegalStateException refused(Class<?> type, String why) {
        return new IllegalStateException("The action " + type.getName() + " cannot be served: " + why);
    }

    /** One recorded call. */
    private static final class Call implements HttpCall.Request {

        final String method;
        final String route;
        final Map<String, Object> path = new LinkedHashMap<>();
        final Map<String, Object> query = new LinkedHashMap<>();
        Object body;
        boolean bodySet;
        JsonCodec<?> bodyCodec;
        final List<ApiError> errors = new ArrayList<>();
        JsonCodec<?> answer;
        ApiSession session;
        boolean made;

        Call(String method, String route) {
            this.method = method;
            this.route = route;
        }

        @Override
        public HttpCall.Request path(String name, Object value) {
            path.put(name, value);
            return this;
        }

        @Override
        public HttpCall.Request query(String name, Object value) {
            query.put(name, value);
            return this;
        }

        @Override
        public <T> HttpCall.Request body(T value, JsonCodec<T> codec) {
            body = value;
            bodySet = true;
            bodyCodec = Objects.requireNonNull(codec, "codec");
            return this;
        }

        @Override
        public HttpCall.Request errors(ApiError... declared) {
            errors.addAll(List.of(declared));
            return this;
        }

        @Override
        public <R> ApiReply<R> call(ApiSession session, JsonCodec<R> answer) {
            this.session = session;
            this.answer = Objects.requireNonNull(answer, "answer");
            this.made = true;
            return new ApiReply<>(null, ApiTiming.NONE, Map.of());
        }
    }

    /** The {@link HttpCall} that records. */
    private static final class Recording implements HttpCall {

        final List<Call> calls = new ArrayList<>();

        private Call start(String method, String route) {
            var call = new Call(method, route);
            calls.add(call);
            return call;
        }

        Call single(Class<?> type) {
            if (calls.size() != 1 || !calls.get(0).made) {
                throw refused(type, "its remote does not make exactly one complete call (it made " + calls.size()
                        + ")");
            }
            return calls.get(0);
        }

        @Override
        public Request get(String route) {
            return start("GET", route);
        }

        @Override
        public Request post(String route) {
            return start("POST", route);
        }

        @Override
        public Request put(String route) {
            return start("PUT", route);
        }

        @Override
        public Request patch(String route) {
            return start("PATCH", route);
        }

        @Override
        public Request delete(String route) {
            return start("DELETE", route);
        }
    }

}
