package br.com.wdc.framework.auth;

/**
 * What the sign-in and the sessions count, for a host to put in its metrics: the framework takes no metrics library.
 * Each call is cheap and must not throw. {@link #NONE} counts nothing.
 */
public interface AuthMeters {

    /** Counts nothing. */
    AuthMeters NONE = new AuthMeters() {
    };

    /** A sign-in succeeded. */
    default void signedIn() {
    }

    /** A sign-in was refused: a wrong password, an unknown user, a bad nonce, or a user that changed meanwhile. */
    default void refused() {
    }

    /** A sign-in was refused before checking, while its account must wait after too many failures. */
    default void throttled() {
    }

    /** A session was renewed by its refresh token. */
    default void renewed() {
    }

    /** A copy of a session held here was dropped because another instance changed it. */
    default void changedElsewhere() {
    }
}
