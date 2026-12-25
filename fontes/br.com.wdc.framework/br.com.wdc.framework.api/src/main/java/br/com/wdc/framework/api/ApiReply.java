package br.com.wdc.framework.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What a call of an action got back: the body, how long it took and the headers of the answer. An action's contract
 * makes its {@code Outcome} of it ({@link ActionContract#outcomeOf}).
 *
 * @param body    the answer's body, read with the codec of the call; {@code null} for none
 * @param timing  how long the call took
 * @param headers the answer's headers, by lower-case name
 * @param <T>     the type of the body
 */
public record ApiReply<T>(T body, ApiTiming timing, Map<String, String> headers) {

    public ApiReply {
        var named = new LinkedHashMap<String, String>();
        if (headers != null) {
            headers.forEach((name, value) -> named.putIfAbsent(name.toLowerCase(Locale.ROOT), value));
        }
        headers = Collections.unmodifiableMap(named);
    }

    /** The value of the header {@code name}, whatever its case; {@code null} when the answer has none. */
    public String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }
}
