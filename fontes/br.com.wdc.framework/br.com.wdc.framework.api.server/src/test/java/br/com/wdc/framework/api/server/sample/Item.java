package br.com.wdc.framework.api.server.sample;

import java.util.List;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.JsonField;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;

public record Item(Long id, String name, @JsonField(nullable = true) List<String> tags) {

    public static final JsonCodec<Item> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, Item value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("id");
            Codecs.LONG.write(out, value.id);
            out.name("name");
            Codecs.STRING.write(out, value.name);
            out.name("tags");
            Codecs.listOf(Codecs.STRING).write(out, value.tags);
            out.endObject();
        }

        @Override
        public Item read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            Long id = null;
            String name = null;
            List<String> tags = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "id" -> id = Codecs.LONG.read(in);
                    case "name" -> name = Codecs.STRING.read(in);
                    case "tags" -> tags = Codecs.listOf(Codecs.STRING).read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new Item(id, name, tags);
        }
    };

}
