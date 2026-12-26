package br.com.wdc.framework.domain.security;

import java.util.Locale;

import br.com.wdc.framework.commons.lang.Spaces;

/**
 * The login as an application compares it: two logins with the same key are the same login.
 * <p>
 * A login is kept as it was written (what the screens show), and beside it its key, which the database keeps unique
 * and a sign-in looks the user up by. This is the one place that says what the key is: the users' repository writes it
 * with every login it writes, the sign-in computes it from the name typed, and the count of failed sign-ins and the
 * challenges are kept under it ({@code framework-auth}) — so "Admin " signs in as {@code admin}, and no one can register
 * {@code ADMIN} beside {@code admin}.
 */
public final class LoginKey {

    /**
     * The longest login: one rule for every table that keeps a login, a session's and a sign-in's included, so a login
     * that is stored can always sign in.
     */
    public static final int MAX_LENGTH = 100;

    /**
     * The width of a column that keeps the key: twice the login's. Lower case can be longer than the text it comes
     * from ({@code İ} becomes two characters), and never more than twice as long.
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
