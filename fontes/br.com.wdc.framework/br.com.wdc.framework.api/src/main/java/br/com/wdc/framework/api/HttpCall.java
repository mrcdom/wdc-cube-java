package br.com.wdc.framework.api;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * How an action is called over REST. The {@code remote} of an action is one call through it, in a straight line:
 *
 * <pre>
 * return HttpCall.current().get("/products/{productId}")
 *         .path("productId", action.productId())
 *         .errors(ProductStructs.Error.NOT_FOUND)
 *         .call(session, ProductItem.CODEC);
 * </pre>
 *
 * No branch may change the method, the route, the values sent or the errors declared: the server learns the route of
 * an action by recording this call, once, when it starts.
 * <p>
 * The instance in {@link #BEAN} serves every call, from any thread, and keeps no session: each method starts a new
 * {@link Request}, and the session goes in {@link Request#call}.
 */
public interface HttpCall {

    /** The one of the process: a {@link RestHttpCall} where actions go over REST. */
    AtomicReference<HttpCall> BEAN = new AtomicReference<>();

    /** Starts a {@code GET}: a read. */
    Request get(String route);

    /** Starts a {@code POST}: a write, carried out once per call. */
    Request post(String route);

    /** Starts a {@code PUT}: a write, carried out once per call. */
    Request put(String route);

    /** Starts a {@code PATCH}: a write, carried out once per call. */
    Request patch(String route);

    /** Starts a {@code DELETE}: a write, carried out once per call. */
    Request delete(String route);

    /** One call: gathers the route's values, the query, the body and the errors declared, and is made. */
    interface Request {

        /** Fills the part {@code {name}} of the route; the name is the name of the action's field. */
        Request path(String name, Object value);

        /**
         * Adds a query parameter, named after the action's field; a collection goes as the parameter repeated, and a
         * {@code null} does not go.
         */
        Request query(String name, Object value);

        /** The body: one field of the action, with its codec. */
        <T> Request body(T value, JsonCodec<T> codec);

        /** The failures of the action's subject it may answer; those of {@link Api.Error} need no declaring. */
        Request errors(ApiError... errors);

        /**
         * Makes the call.
         *
         * @param session the session the action's {@code run} got
         * @param answer  the codec of the answer; {@link Codecs#VOID} for none, {@link Codecs#BYTES} for raw bytes
         * @return the answer's body, how long the call took and the answer's headers: what the action's
         *         {@code Outcome} is made of
         * @throws ApiException with a declared item, or one of {@link Api.Error}
         */
        <R> ApiReply<R> call(ApiSession session, JsonCodec<R> answer);
    }

    /** The {@code HttpCall} of the calling thread: the one {@link #using} put there, or else {@link #BEAN}. */
    static HttpCall current() {
        var local = Local.CURRENT.get();
        if (local != null) {
            return local;
        }
        var bean = BEAN.get();
        if (bean == null) {
            throw new IllegalStateException("No HttpCall: the action is not bound to its implementation, and "
                    + "HttpCall.BEAN is not set");
        }
        return bean;
    }

    /** Runs {@code work} with {@code httpCall} as the calling thread's {@link #current()} one: what records a call. */
    static <T> T using(HttpCall httpCall, Supplier<T> work) {
        var previous = Local.CURRENT.get();
        Local.CURRENT.set(httpCall);
        try {
            return work.get();
        } finally {
            Local.CURRENT.set(previous);
        }
    }

    /** The holder of the thread's {@code HttpCall}. */
    final class Local {

        static final ThreadLocal<HttpCall> CURRENT = new ThreadLocal<>();

        private Local() {
            // prevent instantiation
        }
    }

}
