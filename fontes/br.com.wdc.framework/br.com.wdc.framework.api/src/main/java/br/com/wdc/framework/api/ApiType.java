package br.com.wdc.framework.api;

import java.util.List;
import java.util.Objects;

/**
 * The type of a body an action takes or answers, for the API's description: a class, or a list of one. It needs no
 * reflection, so the contract compiles to the browser.
 *
 * @param raw     the class; {@link List} for a list
 * @param element the type of each element of a list; {@code null} for any other
 */
public record ApiType(Class<?> raw, ApiType element) {

    public ApiType {
        Objects.requireNonNull(raw, "raw");
        if ((raw == List.class) != (element != null)) {
            throw new IllegalArgumentException("A list, and only a list, has the type of its elements");
        }
    }

    /** The class itself. */
    public static ApiType of(Class<?> type) {
        return new ApiType(type, null);
    }

    /** A list of {@code element}. */
    public static ApiType listOf(ApiType element) {
        return new ApiType(List.class, Objects.requireNonNull(element, "element"));
    }

    /** A list of {@code element}. */
    public static ApiType listOf(Class<?> element) {
        return listOf(of(element));
    }

    /** Whether it is a list. */
    public boolean isList() {
        return element != null;
    }

}
