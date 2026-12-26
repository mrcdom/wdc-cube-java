package br.com.wdc.framework.api.session;

import java.util.Collection;
import java.util.List;

import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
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
    public record SessionToken(
            @Schema(description = "The token") String token) {

        public static final JsonCodec<SessionToken> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, SessionToken value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("token");
                Codecs.STRING.write(out, Codecs.required(value.token, "token", "the token"));
                out.endObject();
            }

            @Override
            public SessionToken read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                String token = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "token" -> token = Codecs.STRING.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new SessionToken(Codecs.required(token, "token", "the token"));
            }
        };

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

        private static final JsonCodec<List<String>> ROLES = Codecs.listOf(Codecs.STRING);

        public static final JsonCodec<SessionUser> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, SessionUser value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("id");
                Codecs.LONG.write(out, value.id);
                out.name("name");
                Codecs.STRING.write(out, value.name);
                out.name("roles");
                ROLES.write(out, value.roles);
                out.endObject();
            }

            @Override
            public SessionUser read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Long id = null;
                String name = null;
                List<String> roles = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "id" -> id = Codecs.LONG.read(in);
                        case "name" -> name = Codecs.STRING.read(in);
                        case "roles" -> roles = ROLES.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new SessionUser(id, name, roles);
            }
        };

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
    public record SignedIn(
            @Schema(description = "Who the session is for") SessionUser user,
            @Schema(description = "The token each action carries, as `Authorization: Bearer`, until it expires")
            String accessToken,
            @Schema(description = "The token that renews the session; replaced at each renewal") String refreshToken,
            @Schema(description = "When the access token expires (ISO-8601, UTC)") String expiresAt,
            @Schema(description = "The server's SCRAM signature (Base64): proof that it holds the user's verifier; "
                    + "only on a sign-in with the password") String serverSignature,
            @Schema(description = "The token that opens a new session later, without the password; only on a "
                    + "sign-in with the password") String persistentToken) {

        public static final JsonCodec<SignedIn> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, SignedIn value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("user");
                SessionUser.CODEC.write(out, value.user);
                out.name("accessToken");
                Codecs.STRING.write(out, value.accessToken);
                out.name("refreshToken");
                Codecs.STRING.write(out, value.refreshToken);
                out.name("expiresAt");
                Codecs.STRING.write(out, value.expiresAt);
                // an optional field without a value stays out of the message
                if (value.serverSignature != null) {
                    out.name("serverSignature");
                    Codecs.STRING.write(out, value.serverSignature);
                }
                if (value.persistentToken != null) {
                    out.name("persistentToken");
                    Codecs.STRING.write(out, value.persistentToken);
                }
                out.endObject();
            }

            @Override
            public SignedIn read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                SessionUser user = null;
                String accessToken = null;
                String refreshToken = null;
                String expiresAt = null;
                String serverSignature = null;
                String persistentToken = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "user" -> user = SessionUser.CODEC.read(in);
                        case "accessToken" -> accessToken = Codecs.STRING.read(in);
                        case "refreshToken" -> refreshToken = Codecs.STRING.read(in);
                        case "expiresAt" -> expiresAt = Codecs.STRING.read(in);
                        case "serverSignature" -> serverSignature = Codecs.STRING.read(in);
                        case "persistentToken" -> persistentToken = Codecs.STRING.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new SignedIn(user, accessToken, refreshToken, expiresAt, serverSignature, persistentToken);
            }
        };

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
