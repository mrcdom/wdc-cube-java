package br.com.wdc.framework.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * The application's users, as the sign-in and the sessions need them: the one interface an application implements.
 * The framework keeps everything else — the challenges, the failures, the sessions, the persistent sign-ins, the tokens
 * and the per-account wait.
 * <p>
 * Each call reads the users as they are stored now, outside the repositories' data policies: it may be called with no
 * user signed in. The application ends a user's sessions when the user's login, password or roles change, or the user
 * is deleted ({@link br.com.wdc.framework.domain.security.AuthenticationService#endSessionsOf}), once that change
 * commits.
 */
public interface AuthUsers {

    /**
     * The user whose login this is, compared by its key ({@link br.com.wdc.framework.domain.security.LoginKey#of}):
     * "Admin " is {@code admin}. {@code null} when there is none.
     */
    AuthUser byLogin(String login);

    /** The user; {@code null} when there is no such user. */
    AuthUser byId(long userId);

    /**
     * A stamp of what a user's sessions stand on — the login, the roles and the verifier, for one — as one digest
     * (SHA-256, Base64): each part with its length, so the parts cannot run into one another. A password written again
     * gets a new salt, so even the same password changes it.
     */
    static String stamp(String... parts) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (var part : parts) {
                var bytes = (part == null ? "" : part).getBytes(StandardCharsets.UTF_8);
                digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
                digest.update(bytes);
            }
            return Base64.getEncoder()
                    .encodeToString(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("SHA-256 not available", e);
        }
    }
}
