package br.com.wdc.store.api.session;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A user's answer to the challenge: the proof that they know the password, which itself
 * never leaves the client.
 *
 * @param userName who signs in
 * @param proof the client's SCRAM proof, in Base64
 * @param nonce the nonce of the challenge made for {@code userName}
 */
@Schema(description = "A user's answer to the challenge: the proof that they know the password, which itself never "
        + "leaves the client.")
public record Credentials(
        @Schema(description = "Who signs in") String userName,
        @Schema(description = "The client's SCRAM proof, in Base64") String proof,
        @Schema(description = "The nonce of the challenge made for `userName`") String nonce) {

    public static final JsonCodec<Credentials> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Credentials value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("userName");
            Codecs.STRING.write(out, value.userName);
            out.name("proof");
            Codecs.STRING.write(out, value.proof);
            out.name("nonce");
            Codecs.STRING.write(out, value.nonce);
            out.endObject();
        }

        @Override
        public Credentials read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            String userName = null;
            String proof = null;
            String nonce = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "userName" -> userName = Codecs.STRING.read(in);
                    case "proof" -> proof = Codecs.STRING.read(in);
                    case "nonce" -> nonce = Codecs.STRING.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new Credentials(userName, proof, nonce);
        }
    };

}
