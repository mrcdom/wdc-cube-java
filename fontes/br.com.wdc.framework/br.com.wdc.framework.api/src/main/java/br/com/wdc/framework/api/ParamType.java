package br.com.wdc.framework.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import br.com.wdc.framework.commons.lang.Spaces;

/**
 * The type of a path or query parameter: how its value is written in a URL and read back. Its {@link #schemaType()},
 * {@link #schemaFormat()} and {@link #enumNames()} are its OpenAPI type. A number, a boolean or an enum item is read
 * without the white space around it, a no-break space included ({@link Spaces}); a text is read as it is.
 *
 * @param <T> the type of the value
 */
public final class ParamType<T> {

    /** A text, as it is. */
    public static final ParamType<String> STRING = new ParamType<>("string", null, List.of(), value -> value,
            text -> text);

    /** A whole number of 64 bits. */
    public static final ParamType<Long> LONG = new ParamType<>("integer", "int64", List.of(), String::valueOf,
            text -> Long.valueOf(Spaces.strip(text)));

    /** A whole number of 32 bits. */
    public static final ParamType<Integer> INT = new ParamType<>("integer", "int32", List.of(), String::valueOf,
            text -> Integer.valueOf(Spaces.strip(text)));

    /** A number. */
    public static final ParamType<Double> DOUBLE = new ParamType<>("number", "double", List.of(), String::valueOf,
            text -> Double.valueOf(Spaces.strip(text)));

    /** {@code true} or {@code false}, and nothing else. */
    public static final ParamType<Boolean> BOOLEAN = new ParamType<>("boolean", null, List.of(), String::valueOf,
            ParamType::booleanOf);

    private final String schemaType;
    private final String schemaFormat;
    private final List<String> enumNames;
    private final Function<T, String> formatter;
    private final Function<String, T> parser;

    private ParamType(String schemaType, String schemaFormat, List<String> enumNames, Function<T, String> formatter,
            Function<String, T> parser) {
        this.schemaType = schemaType;
        this.schemaFormat = schemaFormat;
        this.enumNames = enumNames;
        this.formatter = formatter;
        this.parser = parser;
    }

    /** An item of an enum, by its name. */
    public static <E extends Enum<E>> ParamType<E> enumOf(E[] items, Function<String, E> valueOf) {
        var names = new ArrayList<String>();
        for (var item : items) {
            names.add(item.name());
        }
        return new ParamType<>("string", null, Collections.unmodifiableList(names), Enum::name,
                text -> valueOf.apply(Spaces.strip(text)));
    }

    /** The OpenAPI type: {@code string}, {@code integer}, {@code number} or {@code boolean}. */
    public String schemaType() {
        return schemaType;
    }

    /** The OpenAPI format ({@code int64}); {@code null} for none. */
    public String schemaFormat() {
        return schemaFormat;
    }

    /** The names an enum takes; empty for any other type. */
    public List<String> enumNames() {
        return enumNames;
    }

    String format(T value) {
        return formatter.apply(Objects.requireNonNull(value, "value"));
    }

    /** The value of {@code text}; {@link Api.Error#INVALID_INPUT}, naming the parameter, when it is not one. */
    T parse(String name, String text) {
        try {
            var value = parser.apply(text);
            if (value != null) {
                return value;
            }
        } catch (RuntimeException notOne) {
            // refused below
        }
        throw ActionRequest.invalid(name + " is not " + (schemaFormat != null ? schemaFormat : schemaType) + ": '"
                + text + "'");
    }

    private static Boolean booleanOf(String text) {
        var trimmed = Spaces.strip(text);
        if (trimmed.equals("true")) {
            return Boolean.TRUE;
        }
        if (trimmed.equals("false")) {
            return Boolean.FALSE;
        }
        return null;
    }

}
