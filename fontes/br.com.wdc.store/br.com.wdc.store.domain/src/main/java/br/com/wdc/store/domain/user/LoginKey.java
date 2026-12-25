package br.com.wdc.store.domain.user;

import java.util.Locale;

import br.com.wdc.framework.commons.lang.Spaces;

/**
 * The login as the Store compares it: two logins with the same key are the same login.
 * <p>
 * A login is kept as it was written ({@code EN_USER.USERNAME}, what the screens show), and beside it its key
 * ({@code EN_USER.USERNAME_KEY}), which the database keeps unique and a sign-in looks the user up by. This is the one
 * place that says what the key is: the repository writes it with every login it writes, the sign-in computes it from
 * the name typed, and the count of failed sign-ins is kept under it — so "Admin " signs in as {@code admin}, and no one
 * can register {@code ADMIN} beside {@code admin}.
 */
public final class LoginKey {

    /**
     * The longest login: one rule for every table that keeps a login, a session's and a sign-in's included, so a login
     * that is stored can always sign in.
     */
    public static final int MAX_LENGTH = 100;

    /**
     * The width of {@code EN_USER.USERNAME_KEY}: twice the login's column. Lower case can be longer than the text it
     * comes from ({@code İ} becomes two characters), and never more than twice as long.
     */
    public static final int COLUMN_WIDTH = 510;

    private LoginKey() {
    }

    /** {@code userName} without the white space around it (the no-break spaces included), in lower case. */
    public static String of(String userName) {
        return Spaces.strip(userName)
                .toLowerCase(Locale.ROOT);
    }
}
