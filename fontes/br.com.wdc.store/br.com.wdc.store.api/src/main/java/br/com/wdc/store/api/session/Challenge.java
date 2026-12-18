package br.com.wdc.store.api.session;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The server's challenge for a user's SCRAM-SHA-256 sign-in: a single-use nonce and the
 * parameters of the user's verifier, so the client derives the same key. An unknown user gets made-up parameters,
 * the same every time.
 *
 * @param nonce the single-use nonce
 * @param salt the salt of the verifier, in Base64
 * @param iterations the iterations of the verifier
 * @param expiresAt when the nonce expires, ISO-8601
 */
@Schema(description = "The server's challenge for a user's SCRAM-SHA-256 sign-in: a single-use nonce and the "
        + "parameters of the user's verifier, so the client derives the same key. An unknown user gets made-up "
        + "parameters, the same every time.")
public record Challenge(
        @Schema(description = "The single-use nonce") String nonce,
        @Schema(description = "The salt of the verifier, in Base64") String salt,
        @Schema(description = "The iterations of the verifier") Integer iterations,
        @Schema(description = "When the nonce expires, ISO-8601") String expiresAt) {

    public static final JsonCodec<Challenge> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Challenge value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("nonce");
            Codecs.STRING.write(out, value.nonce);
            out.name("salt");
            Codecs.STRING.write(out, value.salt);
            out.name("iterations");
            Codecs.INTEGER.write(out, value.iterations);
            out.name("expiresAt");
            Codecs.STRING.write(out, value.expiresAt);
            out.endObject();
        }

        @Override
        public Challenge read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            String nonce = null;
            String salt = null;
            Integer iterations = null;
            String expiresAt = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "nonce" -> nonce = Codecs.STRING.read(in);
                    case "salt" -> salt = Codecs.STRING.read(in);
                    case "iterations" -> iterations = Codecs.INTEGER.read(in);
                    case "expiresAt" -> expiresAt = Codecs.STRING.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new Challenge(nonce, salt, iterations, expiresAt);
        }
    };

}
