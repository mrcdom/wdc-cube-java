package br.com.wdc.framework.api;

import java.util.List;

/**
 * A failure an action may answer with. Each subject of an API has an enum of its own that implements it
 * ({@code PurchaseStructs.Error}), and {@link Api.Error} has the ones every action may answer.
 * <p>
 * The {@link #code()} is what travels: the subject and the name of the item, as in {@code purchase.INVALID_ITEM}. A
 * screen shows the failure by its code, from its text catalog; the {@link #message()} is for a REST client and for
 * the log.
 */
public interface ApiError {

    /**
     * The suffixes of the name of the class that declares an error that are not part of its subject: {@code Error}
     * ({@code PurchaseError} → {@code purchase}) and {@code Structs}, the class that holds what the actions of a subject
     * share ({@code PurchaseStructs.Error} → {@code purchase}).
     */
    List<String> SUFFIXES = List.of("Error", "Structs");

    /** The HTTP status of the answer. */
    int status();

    /** The message in English, for a REST client and for the log. */
    String message();

    /** The name of the item, as the enum gives it. */
    String name();

    /** The subject and the name of the item: {@code purchase.INVALID_ITEM}. */
    default String code() {
        return subjectOf(this) + "." + name();
    }

    /**
     * The subject of an error: the simple name of the class that declares it — the enum, or the class an enum is nested
     * in — without one of the {@link #SUFFIXES} and with a lower-case first letter ({@code PurchaseStructs.Error} →
     * {@code purchase}, {@code Api.Error} → {@code api}).
     */
    static String subjectOf(ApiError error) {
        if (!(error instanceof Enum<?> item)) {
            throw new IllegalArgumentException("An ApiError is an item of an enum: " + error.getClass().getName());
        }
        var type = item.getDeclaringClass();
        var owner = type.getEnclosingClass() != null ? type.getEnclosingClass() : type;
        var name = owner.getSimpleName();
        for (var suffix : SUFFIXES) {
            if (name.endsWith(suffix) && name.length() > suffix.length()) {
                name = name.substring(0, name.length() - suffix.length());
                break;
            }
        }
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

}
