package br.com.wdc.framework.api;

/**
 * The session of an application's actions: its {@link ActionRunner} sends its access token with each action that is
 * not public ({@link SessionTransport} over REST; in the server's process, the runner resolves its user from it).
 * <p>
 * A session carries the access token of a sign-in. When the server refuses it as expired, {@link #renew(String)} is
 * asked once to get another one, and the call is made again with what {@link #accessToken()} gives then.
 */
public interface ApiSession {

    /** No session: for the public actions ({@link ActionContract#isPublic()}), and for whoever has not signed in. */
    ApiSession ANONYMOUS = () -> null;

    /** The access token, sent as {@code Authorization: Bearer}; {@code null} for no session. */
    String accessToken();

    /**
     * Renews the access token the server refused as expired.
     *
     * @param refused the access token that was refused
     * @return {@code true} when the session now has another access token — renewed here, or by another call refused at
     *         the same time — so the call is made again with it; {@code false} when the session is over
     */
    default boolean renew(String refused) {
        return false;
    }

    /** A session that holds one access token and cannot renew it. */
    static ApiSession bearer(String accessToken) {
        return () -> accessToken;
    }

}
