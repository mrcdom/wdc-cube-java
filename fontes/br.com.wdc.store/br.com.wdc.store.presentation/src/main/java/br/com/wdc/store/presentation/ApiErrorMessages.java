package br.com.wdc.store.presentation;

import java.util.LinkedHashMap;

import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.store.i18n.Message;

/**
 * The text of an action's failure, by its code: the catalog has one per item of every error enum, under
 * {@code apiError.<subject>.<name in lower camel case>} ({@code purchase.INVALID_ITEM} is
 * {@code apiError.purchase.invalidItem}), with the failure's params as its arguments.
 */
public final class ApiErrorMessages {

    public static final String PREFIX = "apiError.";

    private ApiErrorMessages() {
    }

    /** The message of {@code failure}, its params as the arguments. */
    public static Message of(ApiException failure) {
        return new Message(keyOf(failure.code()), new LinkedHashMap<String, Object>(failure.params()));
    }

    /** The catalog key of {@code error}. */
    public static String keyOf(ApiError error) {
        return keyOf(error.code());
    }

    /** The catalog key of an error code ({@code subject.NAME}). */
    public static String keyOf(String code) {
        var dot = code.lastIndexOf('.');
        return PREFIX + code.substring(0, dot + 1) + lowerCamel(code.substring(dot + 1));
    }

    private static String lowerCamel(String name) {
        var out = new StringBuilder(name.length());
        var upper = false;
        for (var c : name.toCharArray()) {
            if (c == '_') {
                upper = true;
            } else {
                out.append(upper ? Character.toUpperCase(c) : Character.toLowerCase(c));
                upper = false;
            }
        }
        return out.toString();
    }

}
