package br.com.wdc.store.i18n;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A text to show, as a key of the catalog ({@link StoreMessages}) and the values of its {@code {placeholders}}: what
 * the presentation puts in a scope instead of the text itself, so that each view shows it in the user's language.
 * Remotely it travels as {@code {"key": ..., "args": {...}}}. Made by the factories of {@link Messages}, one per key,
 * with a parameter per placeholder, typed by it.
 *
 * <p>
 * An argument is a {@code String} or a {@code Message} of its own. A number, a date and a date-time travel as strings:
 * a plain decimal ({@link #number}), an ISO local date ({@link #date}), an ISO instant ({@link #dateTime}); the view
 * formats them in the user's language, by the type the placeholder declares.
 * </p>
 */
public record Message(String key, Map<String, Object> args) {

    /** An argument given as {@code null} shows as nothing; one that is neither a string nor a message, as its text. */
    public Message {
        if (args == null || args.isEmpty()) {
            args = Map.of();
        } else {
            var copy = new LinkedHashMap<String, Object>();
            args.forEach((name, value) -> copy.put(name, argument(value)));
            args = Collections.unmodifiableMap(copy);
        }
    }

    /** A message of {@code key}, with its arguments as name, value, name, value... */
    public static Message of(String key, Object... nameValue) {
        if (nameValue.length % 2 != 0) {
            throw new IllegalArgumentException("Arguments go in name, value pairs");
        }
        var args = new LinkedHashMap<String, Object>();
        for (int i = 0; i < nameValue.length; i += 2) {
            args.put(String.valueOf(nameValue[i]), nameValue[i + 1]);
        }
        return new Message(key, args);
    }

    /**
     * The message of a value as it travels ({@code {"key": ..., "args": {...}}}, its nested messages alike);
     * {@code null} when the value is not one.
     */
    public static Message fromWire(Object wire) {
        if (!(wire instanceof Map<?, ?> map) || !(map.get("key") instanceof String key) || key.isEmpty()) {
            return null;
        }
        var args = new LinkedHashMap<String, Object>();
        if (map.get("args") instanceof Map<?, ?> wireArgs) {
            wireArgs.forEach((name, value) -> {
                var nested = value instanceof Map<?, ?> ? fromWire(value) : null;
                args.put(String.valueOf(name), nested != null ? nested : value);
            });
        }
        return new Message(key, args);
    }

    /**
     * A number as it travels: a plain decimal, without exponent or trailing zeros ({@code 1234.5}, {@code -3});
     * {@code null} for none. A double that is not finite goes as its text and shows as it is.
     */
    public static String number(Number value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }
        if (value instanceof Double || value instanceof Float) {
            var real = value.doubleValue();
            if (Double.isNaN(real) || Double.isInfinite(real)) {
                return value.toString();
            }
            return new BigDecimal(value.toString()).stripTrailingZeros()
                    .toPlainString();
        }
        return value.toString();
    }

    /** A date as it travels: ISO ({@code 2026-12-18}); {@code null} for none. */
    public static String date(LocalDate value) {
        return value != null ? value.toString() : null;
    }

    /** A date-time as it travels: an ISO instant ({@code 2026-12-18T13:40:00Z}); {@code null} for none. */
    public static String dateTime(Instant value) {
        return value != null ? value.toString() : null;
    }

    /** The text in {@code language} (a tag such as {@code en-US}, {@code pt-BR}, {@code pt}), nested messages alike. */
    public String in(String language) {
        var values = new LinkedHashMap<String, Object>(args);
        values.replaceAll((name, value) -> value instanceof Message nested ? nested.in(language) : value);
        return StoreMessages.format(language, key, values);
    }

    private static Object argument(Object value) {
        if (value == null) {
            return "";
        }
        return value instanceof Message ? value : String.valueOf(value);
    }
}
