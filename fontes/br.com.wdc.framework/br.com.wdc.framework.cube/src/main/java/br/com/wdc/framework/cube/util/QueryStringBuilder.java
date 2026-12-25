package br.com.wdc.framework.cube.util;

import java.nio.charset.StandardCharsets;
import java.util.Map;


import br.com.wdc.framework.commons.lang.CoerceUtils;

/**
 * Helps to build a query string
 */
public class QueryStringBuilder {

    private final StringBuilder query = new StringBuilder();

    /**
     * Appends {@code name=value}, the value percent-encoded: an empty value is written {@code name=}, and reads back
     * empty, one of spaces is encoded as any other; only a {@code null} is left out.
     */
    private void appendValue(final String name, final Object value) {
        if (value == null) {
            return;
        }
        var svalue = CoerceUtils.asString(value);
        if (svalue == null) {
            return;
        }
        if (!this.query.isEmpty()) {
            this.query.append('&');
        }
        encode(this.query, name);
        this.query.append('=');
        encode(this.query, svalue);
    }

    /**
     * Appends each parameter: an array or an {@link Iterable} gives a {@code name=value} for each of its values, in
     * order; a {@code null} value is left out.
     */
    public QueryStringBuilder append(final Map<String, Object> parameters) {
        for (var entry : parameters.entrySet()) {
            var value = entry.getValue();
            if (value == null) {
                continue;
            }

            String name = entry.getKey();

            if (value.getClass().isArray()) {
                for (int i = 0, iSize = ReflectArrayCompat.getLength(value); i < iSize; i++) {
                    this.appendValue(name, ReflectArrayCompat.get(value, i));
                }
            } else if (value instanceof Iterable<?> values) {
                for (var each : values) {
                    this.appendValue(name, each);
                }
            } else {
                this.appendValue(name, value);
            }
        }
        return this;
    }

    private static final String HEX = "0123456789ABCDEF";

    /**
     * Percent-encodes in UTF-8 all but the unreserved characters (RFC 3986): a value with {@code &}, {@code =},
     * {@code %}, {@code +} or a space reads back the same through {@link QueryStringParser}.
     */
    static void encode(StringBuilder out, String text) {
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '.'
                    || c == '_' || c == '~') {
                out.append((char) c);
            } else {
                out.append('%').append(HEX.charAt(c >> 4)).append(HEX.charAt(c & 0xF));
            }
        }
    }

    @Override
    public String toString() {
        return this.query.toString();
    }

}