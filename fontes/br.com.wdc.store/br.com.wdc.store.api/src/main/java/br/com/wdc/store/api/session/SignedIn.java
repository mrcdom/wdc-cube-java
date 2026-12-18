package br.com.wdc.store.api.session;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A session that started: who signed in and the session's tokens.
 *
 * @param user who signed in
 * @param accessToken what each action carries, until it expires
 * @param refreshToken what renews the access token
 * @param expiresAt when the access token expires, ISO-8601
 * @param serverSignature the server's SCRAM signature, in Base64, that the client checks; only on a sign-in by
 *        password
 * @param persistentToken what signs the user in again when the application is opened again (remember me);
 *        {@code null} on a renewal
 */
@Schema(description = "A session that started: who signed in and the session's tokens.")
public record SignedIn(
        @Schema(description = "Who signed in") SessionUser user,
        @Schema(description = "What each action carries, until it expires") String accessToken,
        @Schema(description = "What renews the access token") String refreshToken,
        @Schema(description = "When the access token expires, ISO-8601") String expiresAt,
        @Schema(description = "The server's SCRAM signature, in Base64, that the client checks; only on a sign-in by "
                + "password") String serverSignature,
        @Schema(description = "What signs the user in again when the application is opened again (remember me); "
                + "`null` on a renewal") String persistentToken) {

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
            out.name("serverSignature");
            Codecs.STRING.write(out, value.serverSignature);
            out.name("persistentToken");
            Codecs.STRING.write(out, value.persistentToken);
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
