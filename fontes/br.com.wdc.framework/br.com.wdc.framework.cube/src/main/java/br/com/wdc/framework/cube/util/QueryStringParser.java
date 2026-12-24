package br.com.wdc.framework.cube.util;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.commons.lang.CoerceUtils;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.CubeIntent;

/**
 * Reads a query string into the parameters of a {@link CubeIntent}: {@code +} is a space, {@code %XX} sequences are
 * UTF-8 bytes, a name repeated keeps every value, and a name without {@code =} is ignored — what
 * {@link QueryStringBuilder} writes, read back the same.
 */
public final class QueryStringParser {

    private static final Log LOG = Log.getLogger(QueryStringParser.class);

    private QueryStringParser() {

    }

    /** Reads {@code data} into {@code url}'s parameters, in UTF-8; nothing, when it is blank. */
    public static void parse(final CubeIntent url, final String data) {
        parse(url, data, StandardCharsets.UTF_8);
    }

    /**
     * Reads {@code data} into {@code url}'s parameters, the {@code %XX} bytes decoded in {@code encoding} (UTF-8 when
     * {@code null}); nothing, when it is blank.
     */
    public static void parse(final CubeIntent url, final String data, final Charset encoding) {
        if (StringUtils.isNotBlank(data)) {
            var charset = charsetOf(encoding);
            try {
                read(url, data.getBytes(charset), charset);
            } catch (RuntimeException exn) {
                LOG.warn("Parsing URL: {}", exn.getMessage());
            }
        }
    }

    private static Charset charsetOf(Charset encoding) {
        return encoding != null ? encoding : StandardCharsets.UTF_8;
    }

    /**
     * Convert a byte character value to hex-decimal digit value.
     *
     * @param b the character value byte
     * @return the value, or {@code -1} if the character is not a hexadecimal digit
     */
    private static byte convertHexDigit(final byte b) {
        if (b >= '0' && b <= '9') {
            return (byte) (b - '0');
        }
        if (b >= 'a' && b <= 'f') {
            return (byte) (b - 'a' + 10);
        }
        if (b >= 'A' && b <= 'F') {
            return (byte) (b - 'A' + 10);
        }
        return -1;
    }

    /**
     * Puts the name and value pair in the intent: a name read again keeps every value, in the order read.
     *
     * @param url   The intent to populate
     * @param name  The parameter name
     * @param value The parameter value
     */
    private static void putMapEntry(final CubeIntent url, final String name, final String value) {
        var oldValue = url.getParameterValue(name);

        if (oldValue == null) {
            url.setParameter(name, value);
        } else if (oldValue instanceof String[] values) {
            var array = Arrays.copyOf(values, values.length + 1);
            array[values.length] = value;
            url.setParameter(name, array);
        } else {
            url.setParameter(name, new String[] { CoerceUtils.asString(oldValue), value });
        }
    }

    /**
     * Reads {@code name=value} pairs joined by {@code &} into {@code url}'s parameters: on the UTF-8 bytes of
     * {@code data}, {@code +} is a space and {@code %} with two hex digits is a byte; a {@code %} not followed by two
     * hex digits, as in an address typed by hand or cut short, stands for itself. Each name and value is read as UTF-8
     * once decoded. Name and value are decoded each on its own, so an encoded {@code =} or {@code &} is part of them.
     */
    public static void parseParameters(final CubeIntent url, final String data) {
        if (data == null || data.isEmpty()) {
            return;
        }
        read(url, data.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    /**
     * {@link #parseParameters(CubeIntent, String)} over bytes already encoded in {@code encoding} (UTF-8 when
     * {@code null}). {@code data} is left as it was.
     */
    public static void parseParameters(final CubeIntent url, final byte[] data, final Charset encoding) {
        if (data == null || data.length == 0) {
            return;
        }
        read(url, data, charsetOf(encoding));
    }

    /** Reads {@code bytes}, decoding each name and value in {@code charset}; {@code bytes} is only read. */
    private static void read(final CubeIntent url, final byte[] bytes, final Charset charset) {
        var out = new byte[bytes.length];
        var ix = 0;
        var ox = 0;
        String key = null;

        while (ix < bytes.length) {
            byte c = bytes[ix++];
            switch ((char) c) {
            case '&' -> {
                if (key != null) {
                    putMapEntry(url, key, new String(out, 0, ox, charset));
                    key = null;
                }
                ox = 0;
            }
            case '=' -> {
                if (key == null) {
                    key = new String(out, 0, ox, charset);
                    ox = 0;
                } else {
                    out[ox++] = c;
                }
            }
            case '+' -> out[ox++] = (byte) ' ';
            case '%' -> {
                // Not followed by two digits, as in an address typed by hand or cut short, it stands for itself
                var encoded = ix + 1 < bytes.length && convertHexDigit(bytes[ix]) >= 0
                        && convertHexDigit(bytes[ix + 1]) >= 0;
                out[ox++] = encoded ? (byte) (convertHexDigit(bytes[ix++]) << 4 | convertHexDigit(bytes[ix++])) : c;
            }
            default -> out[ox++] = c;
            }
        }

        // The last value does not end in '&'. So save it now.
        if (key != null) {
            putMapEntry(url, key, new String(out, 0, ox, charset));
        }
    }

}