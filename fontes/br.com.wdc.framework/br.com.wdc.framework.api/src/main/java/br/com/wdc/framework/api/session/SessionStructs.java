package br.com.wdc.framework.api.session;

import java.util.Collection;
import java.util.List;

import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.JsonField;
import br.com.wdc.framework.api.JsonRecord;
import io.swagger.v3.oas.annotations.media.Schema;

/** What more than one action on the session uses: the structures they share, and the failures they answer. */
public final class SessionStructs {

    private SessionStructs() {
    }

    /**
     * A token of a session, in a request body: the refresh token or the persistent one.
     *
     * @param token the token
     */
    @Schema(description = "A token of a session, in a request body: the refresh token or the persistent one")
    @JsonRecord(what = "the token")
    public record SessionToken(
            @JsonField(required = true)
            @Schema(description = "The token") String token) {

        public static final JsonCodec<SessionToken> CODEC = SessionStructsSessionTokenCodec.INSTANCE;

    }

    /**
     * The signed-in user, as the screens greet them.
     *
     * @param id the user
     * @param name the name the user goes by
     * @param roles the names of the user's roles, in alphabetical order: what the screens offer depends on them;
     *              each action still checks them on the server
     */
    @Schema(description = "The signed-in user, as the server knows it now")
    @JsonRecord
    public record SessionUser(
            @Schema(description = "The user's id") Long id,
            @Schema(description = "The name the user goes by") String name,
            @Schema(description = "The names of the user's roles, in alphabetical order: what the screens offer "
                    + "depends on them; an action that asks for a role checks it again on the server") List<String> roles) {

        public SessionUser {
            roles = roles == null ? List.of() : List.copyOf(roles);
        }

        /** Whether the user holds any of these roles. */
        public boolean holdsAny(Collection<String> wanted) {
            return wanted.stream().anyMatch(roles::contains);
        }

        public static final JsonCodec<SessionUser> CODEC = SessionStructsSessionUserCodec.INSTANCE;

    }

    /**
     * A session that started: who signed in and the session's tokens.
     *
     * @param user who signed in
     * @param accessToken what each action carries, until it expires
     * @param refreshToken what renews the access token
     * @param expiresAt when the access token expires, ISO-8601 (UTC)
     * @param serverSignature the server's SCRAM signature, in Base64, that the client checks; only on a sign-in by
     *        password
     * @param persistentToken what signs the user in again when the application is opened again (remember me);
     *        {@code null} on a renewal
     */
    @Schema(description = "A session opened or renewed: who it is for, and its tokens")
    @JsonRecord
    public record SignedIn(
            @Schema(description = "Who the session is for") SessionUser user,
            @Schema(description = "The token each action carries, as `Authorization: Bearer`, until it expires")
            String accessToken,
            @Schema(description = "The token that renews the session; replaced at each renewal") String refreshToken,
            @Schema(description = "When the access token expires (ISO-8601, UTC)") String expiresAt,
            @JsonField(omitNull = true)
            @Schema(description = "The server's SCRAM signature (Base64): proof that it holds the user's verifier; "
                    + "only on a sign-in with the password") String serverSignature,
            @JsonField(omitNull = true)
            @Schema(description = "The token that opens a new session later, without the password; only on a "
                    + "sign-in with the password") String persistentToken) {

        public static final JsonCodec<SignedIn> CODEC = SessionStructsSignedInCodec.INSTANCE;

    }

    /** The failures of signing in. */
    public enum Error implements ApiError {

        /**
         * The user name or the password is wrong, the nonce is unknown or expired, or the token is not valid: the same
         * answer for all.
         */
        INVALID_CREDENTIALS(401, "The user name or the password is wrong.");

        private final int status;
        private final String message;

        Error(int status, String message) {
            this.status = status;
            this.message = message;
        }

        @Override
        public String subject() {
            return "session";
        }

        @Override
        public int status() {
            return status;
        }

        @Override
        public String message() {
            return message;
        }

    }
}
