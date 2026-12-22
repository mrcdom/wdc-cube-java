package br.com.wdc.framework.cube;

import java.util.Map;
import java.util.function.Function;

/**
 * An error a screen shows: its {@code code}, which tells the views and the tests which error it is, and the
 * {@code message} the view shows, of the application's own type (a key of its text catalog with its arguments, say).
 *
 * @param <M> the type of the message
 */
public record ScopeError<M>(int code, M message) {

    /** No error is {@code null}: there is no code 0. */
    public ScopeError {
        if (code == 0) {
            throw new IllegalArgumentException("An error has a code other than 0: no error is null");
        }
    }

    /**
     * The error a remote client got, {@code {"code": 1, "message": ...}}, with its message read by {@code messageOf};
     * {@code null} when there is none.
     */
    public static <M> ScopeError<M> fromWire(Object wire, Function<Object, M> messageOf) {
        if (!(wire instanceof Map<?, ?> map) || !(map.get("code") instanceof Number code)) {
            return null;
        }
        return new ScopeError<>(code.intValue(), messageOf.apply(map.get("message")));
    }
}
