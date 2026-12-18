package br.com.wdc.store.api.session;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The signed-in user, as the screens greet them.
 *
 * @param id the user
 * @param name the name the user goes by
 */
@Schema(description = "The signed-in user, as the screens greet them.")
public record SessionUser(
        @Schema(description = "The user") Long id,
        @Schema(description = "The name the user goes by") String name) {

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
            out.endObject();
        }

        @Override
        public SessionUser read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            Long id = null;
            String name = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "id" -> id = Codecs.LONG.read(in);
                    case "name" -> name = Codecs.STRING.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new SessionUser(id, name);
        }
    };

}
