package br.com.wdc.framework.api;

/**
 * A failure an action may answer with. Each subject of an API has an enum of its own that implements it
 * ({@code PurchaseError}), and {@link Api.Error} has the ones every action may answer.
 * <p>
 * The {@link #code()} is what travels: the subject and the name of the item, as in {@code purchase.INVALID_ITEM}. A
 * screen shows the failure by its code, from its text catalog; the {@link #message()} is for a REST client and for
 * the log.
 */
public interface ApiError {

    /** The suffix of an error enum's name that is not part of its subject: {@code PurchaseError} → {@code purchase}. */
    String SUFFIX = "Error";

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
     * in — without the suffix {@value #SUFFIX} and with a lower-case first letter ({@code PurchaseError} →
     * {@code purchase}, {@code Api.Error} → {@code api}).
     */
    static String subjectOf(ApiError error) {
        if (!(error instanceof Enum<?> item)) {
            throw new IllegalArgumentException("An ApiError is an item of an enum: " + error.getClass().getName());
        }
        var type = item.getDeclaringClass();
        var owner = type.getEnclosingClass() != null ? type.getEnclosingClass() : type;
        var name = owner.getSimpleName();
        if (name.endsWith(SUFFIX) && name.length() > SUFFIX.length()) {
            name = name.substring(0, name.length() - SUFFIX.length());
        }
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

}
