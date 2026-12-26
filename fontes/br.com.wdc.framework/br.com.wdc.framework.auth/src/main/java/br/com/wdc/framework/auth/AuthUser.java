package br.com.wdc.framework.auth;

import java.util.List;

/**
 * A user as the sign-in and the sessions see them, from the application ({@link AuthUsers}).
 *
 * @param id       the user's id: what a session and a persistent sign-in refer to
 * @param login    the login as it is kept (what the access token carries); the application finds a user by its key
 *                 ({@link br.com.wdc.framework.domain.security.LoginKey})
 * @param name     the name the user goes by, as the session's answer greets them
 * @param verifier the user's SCRAM verifier ({@link br.com.wdc.framework.api.security.ScramVerifier}); {@code null}
 *                 when the user cannot sign in by password
 * @param roles    the names of the roles the user holds now, as the application knows them
 * @param stamp    what the user's sessions stand on, as one value that changes when the login, the roles or the
 *                 verifier do ({@link AuthUsers#stamp}): a persistent sign-in made for one stamp opens nothing once it
 *                 changed. It never leaves the server
 */
public record AuthUser(long id, String login, String name, String verifier, List<String> roles, String stamp) {

    public AuthUser {
        roles = roles == null ? List.of() : List.copyOf(roles);
    }

    /** Whether {@code now}, the user read again, is still what a session was made from. */
    boolean sameAs(AuthUser now) {
        return now != null && this.id == now.id && java.util.Objects.equals(this.login, now.login)
                && this.roles.equals(now.roles) && java.util.Objects.equals(this.verifier, now.verifier)
                && java.util.Objects.equals(this.stamp, now.stamp);
    }
}
