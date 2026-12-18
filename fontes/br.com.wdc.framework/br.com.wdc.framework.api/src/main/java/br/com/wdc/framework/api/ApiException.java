package br.com.wdc.framework.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * An expected failure of an action. The server throws it with the item of an {@link ApiError} enum; over REST it
 * travels as its {@link #code() code}, its message and its parameters, and the client throws it again with the same
 * item. In the same process it reaches the caller as it was thrown.
 * <p>
 * The parameters are the variable part of the failure (a limit, the seconds to wait), by name: a screen that shows the
 * failure from its own text catalog fills its text with them.
 */
public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient ApiError error;
    private final Map<String, String> params;

    /** The failure, with the item's message and no parameters. */
    public ApiException(ApiError error) {
        this(error, error.message(), Map.of());
    }

    /** The failure, with the item's message and parameters. */
    public ApiException(ApiError error, Map<String, String> params) {
        this(error, error.message(), params);
    }

    /**
     * The failure, with a message of its own, which goes in the answer in place of the item's, and parameters.
     *
     * @param params the variable part of the message, by name; empty when there is none
     */
    public ApiException(ApiError error, String message, Map<String, String> params) {
        super(message);
        this.error = Objects.requireNonNull(error, "error");
        this.params = params == null || params.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }

    /** The failure, with a message of its own and the cause, which stays in the log. */
    public ApiException(ApiError error, String message, Throwable cause) {
        super(message, cause);
        this.error = Objects.requireNonNull(error, "error");
        this.params = Map.of();
    }

    /** The item of the failure. */
    public ApiError error() {
        return error;
    }

    /** The code of the failure: {@code purchase.INVALID_ITEM}. */
    public String code() {
        return error.code();
    }

    /** Whether this is the failure {@code item}. */
    public boolean is(ApiError item) {
        return error == item;
    }

    /** The parameters, by name; empty when the failure has none. */
    public Map<String, String> params() {
        return params;
    }

}
