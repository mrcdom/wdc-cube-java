package br.com.wdc.store.api.session;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A token of a session, in a request body: the refresh token or the persistent one.
 *
 * @param token the token
 */
@Schema(description = "A token of a session, in a request body: the refresh token or the persistent one.")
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
            Codecs.STRING.write(out, value.token);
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
            return new SessionToken(token);
        }
    };

}
