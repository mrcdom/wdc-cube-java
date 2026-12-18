package br.com.wdc.store.api.purchase;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A line of a receipt.
 *
 * @param id the line
 * @param description the name of the product
 * @param value what one cost, in US dollars
 * @param quantity how many
 */
@Schema(description = "A line of a receipt.")
public record ReceiptLine(
        @Schema(description = "The line") Long id,
        @Schema(description = "The name of the product") String description,
        @Schema(description = "What one cost, in US dollars") Double value,
        @Schema(description = "How many") Integer quantity) {

    public static final JsonCodec<ReceiptLine> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, ReceiptLine value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("id");
            Codecs.LONG.write(out, value.id);
            out.name("description");
            Codecs.STRING.write(out, value.description);
            out.name("value");
            Codecs.DOUBLE.write(out, value.value);
            out.name("quantity");
            Codecs.INTEGER.write(out, value.quantity);
            out.endObject();
        }

        @Override
        public ReceiptLine read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            Long id = null;
            String description = null;
            Double value = null;
            Integer quantity = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "id" -> id = Codecs.LONG.read(in);
                    case "description" -> description = Codecs.STRING.read(in);
                    case "value" -> value = Codecs.DOUBLE.read(in);
                    case "quantity" -> quantity = Codecs.INTEGER.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new ReceiptLine(id, description, value, quantity);
        }
    };

}
