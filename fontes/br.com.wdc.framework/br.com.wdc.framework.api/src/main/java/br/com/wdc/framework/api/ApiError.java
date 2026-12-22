package br.com.wdc.framework.api;

/**
 * A failure an action may answer with. Each subject of an API has an enum of its own that implements it
 * ({@code PurchaseStructs.Error}), and {@link Api.Error} has the ones every action may answer.
 * <p>
 * The {@link #code()} is what travels: the subject and the name of the item, as in {@code purchase.INVALID_ITEM}. A
 * screen shows the failure by its code, from its text catalog; the {@link #message()} is for a REST client and for
 * the log.
 */
public interface ApiError {

    /** The HTTP status of the answer. */
    int status();

    /** The message in English, for a REST client and for the log. */
    String message();

    /** The name of the item, as the enum gives it. */
    String name();

    /**
     * The subject the error belongs to, as the subject of its actions: {@code purchase}. Each enum says it in a literal,
     * so that a client compiled to JavaScript, which keeps no class names, finds the code.
     */
    String subject();

    /** The subject and the name of the item: {@code purchase.INVALID_ITEM}. */
    default String code() {
        return subject() + "." + name();
    }

}
