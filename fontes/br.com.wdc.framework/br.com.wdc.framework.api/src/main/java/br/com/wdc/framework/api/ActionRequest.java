package br.com.wdc.framework.api;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.wdc.framework.commons.serialization.JsonStreamReader;
import br.com.wdc.framework.commons.serialization.JsonStreamWriter;

/**
 * The request of an action as it crosses the wire: the path variables, the query parameters and the body, as JSON. The
 * contract writes an action into it, and reads one out of it; a value it cannot write or read is
 * {@link Api.Error#INVALID_INPUT}.
 */
public final class ActionRequest {

    private final Map<String, String> pathValues = new LinkedHashMap<>();
    private final List<String[]> queryValues = new ArrayList<>();
    private String bodyJson;

    /** Puts {@code value} where {@code param} goes; a required parameter without a value is refused. */
    public <T> void set(ActionParam<T> param, T value) {
        param.write(this, value);
    }

    /** The value of {@code param}: a required one that is missing, or a value that does not parse, is refused. */
    public <T> T get(ActionParam<T> param) {
        return param.read(this);
    }

    /**
     * Writes the body; a value its codec cannot write (none, a required field missing, a number JSON has not) is
     * refused.
     */
    public <T> void setBody(ActionBody<T> body, T value) {
        if (value == null) {
            throw invalid("The request has no body");
        }
        var out = new JsonStreamWriter();
        try {
            body.codec().write(out, value);
        } catch (ApiException refused) {
            throw refused;
        } catch (RuntimeException notJson) {
            throw invalid("The body cannot be written: " + notJson.getMessage());
        }
        bodyJson = out.result();
    }

    /**
     * Reads the body: a request without one (or with a JSON {@code null}), or one that is not what the action takes,
     * is refused.
     */
    public <T> T body(ActionBody<T> body) {
        if (bodyJson == null || bodyJson.isBlank()) {
            throw invalid("The request has no body");
        }
        T value;
        try {
            value = body.codec().read(new JsonStreamReader(bodyJson));
        } catch (ApiException refused) {
            throw refused;
        } catch (RuntimeException notIt) {
            throw invalid("The body is not what the action takes: " + notIt.getMessage());
        }
        if (value == null) {
            throw invalid("The request has no body");
        }
        return value;
    }

    /** The body as JSON; {@code null} for none. */
    public String bodyJson() {
        return bodyJson;
    }

    /** The body as UTF-8 bytes; {@code null} for none. */
    public byte[] bodyBytes() {
        return bodyJson == null ? null : bodyJson.getBytes(StandardCharsets.UTF_8);
    }

    /** Sets the body as JSON, as the server received it. */
    public ActionRequest bodyJson(String json) {
        this.bodyJson = json;
        return this;
    }

    /** Sets a path variable, decoded, as the server read it from the URL. */
    public ActionRequest pathValue(String name, String value) {
        pathValues.put(name, value);
        return this;
    }

    /** Adds a query value, decoded, as the server read it from the URL. */
    public ActionRequest queryValue(String name, String value) {
        queryValues.add(new String[] { name, value });
        return this;
    }

    /** The path variables, by name. */
    public Map<String, String> path() {
        return Collections.unmodifiableMap(pathValues);
    }

    /** The query parameters, in order, each as {@code {name, value}}; a name repeats for each value. */
    public List<String[]> query() {
        var copy = new ArrayList<String[]>();
        for (var pair : queryValues) {
            copy.add(pair.clone());
        }
        return copy;
    }

    /** {@code route} with its variables replaced and the query string after it, each value percent-encoded. */
    public String uri(String route) {
        var path = new StringBuilder();
        var at = 0;
        while (true) {
            var open = route.indexOf('{', at);
            if (open < 0) {
                path.append(route, at, route.length());
                break;
            }
            var close = route.indexOf('}', open);
            var name = route.substring(open + 1, close);
            var value = pathValues.get(name);
            if (value == null) {
                throw new IllegalStateException("No value for {" + name + "} of " + route);
            }
            path.append(route, at, open).append(encode(value));
            at = close + 1;
        }
        var first = true;
        for (var pair : queryValues) {
            path.append(first ? '?' : '&').append(encode(pair[0])).append('=').append(encode(pair[1]));
            first = false;
        }
        return path.toString();
    }

    void put(ActionParam<?> param, String value) {
        if (param.location() == ActionParam.Location.PATH) {
            pathValues.put(param.name(), value);
        } else {
            queryValues.add(new String[] { param.name(), value });
        }
    }

    /** The one value of {@code param}; {@code null} when absent. A single parameter sent twice is refused. */
    String single(ActionParam<?> param) {
        if (param.location() == ActionParam.Location.PATH) {
            return pathValues.get(param.name());
        }
        var values = all(param);
        if (values.size() > 1) {
            throw invalid(param.name() + " takes one value, and got " + values.size());
        }
        return values.isEmpty() ? null : values.get(0);
    }

    List<String> all(ActionParam<?> param) {
        var values = new ArrayList<String>();
        for (var pair : queryValues) {
            if (pair[0].equals(param.name())) {
                values.add(pair[1]);
            }
        }
        return values;
    }

    /** Percent-encodes a value for a path segment or a query parameter (RFC 3986 unreserved characters stay). */
    static String encode(String value) {
        var sb = new StringBuilder();
        for (var b : value.getBytes(StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xFF);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '.'
                    || c == '_' || c == '~') {
                sb.append(c);
            } else {
                sb.append('%')
                        .append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return sb.toString();
    }

    static ApiException invalid(String why) {
        return new ApiException(Api.Error.INVALID_INPUT, why, Map.of());
    }

}
