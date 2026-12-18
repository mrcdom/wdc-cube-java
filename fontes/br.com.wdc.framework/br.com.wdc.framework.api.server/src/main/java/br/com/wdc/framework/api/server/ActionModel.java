package br.com.wdc.framework.api.server;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Set;

import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.JsonCodec;

/**
 * What the recording of an action's {@code remote} learned about it: how it is called over REST, and which field of
 * the action each value comes from.
 *
 * @param type        the class of the action
 * @param run         its {@code run(ApiSession)}, which carries the OpenAPI annotations and answers its
 *                    {@code Outcome}
 * @param remote      what {@code RUN} held before the server bound it: the call over REST
 * @param method      the HTTP method
 * @param route       the route
 * @param pathFields  the field of each variable segment of the route, by name
 * @param queryFields the field of each query parameter, by name, in the order the call gives them
 * @param bodyField   the field sent as the body; {@code null} for none
 * @param bodyCodec   the codec of the body; {@code null} for none
 * @param answerCodec the codec of the answer
 * @param errors      the failures of its subject it declares
 * @param isPublic    whether it is answered without a session
 */
public record ActionModel(
        Class<?> type,
        Method run,
        ApiRun<Object, Object> remote,
        String method,
        RoutePattern route,
        Map<String, Field> pathFields,
        Map<String, Field> queryFields,
        Field bodyField,
        JsonCodec<Object> bodyCodec,
        JsonCodec<Object> answerCodec,
        List<ApiError> errors,
        boolean isPublic) {

    private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");

    /** Whether it is a write: it runs inside a transaction, and is carried out once per call. */
    public boolean isWrite() {
        return WRITES.contains(method);
    }

    /** Whether it declares {@code error}; those of {@link br.com.wdc.framework.api.Api.Error} need no declaring. */
    public boolean declares(ApiError error) {
        return error instanceof br.com.wdc.framework.api.Api.Error || errors.contains(error);
    }

    /**
     * The type of the answer's body: the first component of the action's {@code Outcome}; {@code Void} when the
     * {@code Outcome} starts with its {@link ApiTiming}, which says the answer has no body.
     */
    public Type answerType() {
        var first = run.getReturnType().getRecordComponents()[0];
        return first.getType() == ApiTiming.class ? Void.class : first.getGenericType();
    }

    /** {@code GET /products/{productId}}, for messages. */
    public String describe() {
        return method + " " + route + " (" + type.getSimpleName() + ")";
    }

}
