package br.com.wdc.store.api.session;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Who a sign-in is for, in a request body.
 *
 * @param userName the user's login
 */
@Schema(description = "Who a sign-in is for, in a request body.")
public record UserName(
        @Schema(description = "The user's login") String userName) {

    public static final JsonCodec<UserName> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, UserName value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("userName");
            Codecs.STRING.write(out, value.userName);
            out.endObject();
        }

        @Override
        public UserName read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            String userName = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "userName" -> userName = Codecs.STRING.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new UserName(userName);
        }
    };

}
