package br.com.wdc.store.api.purchase;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A line of a purchase to record: a product and how many of it. The price is not
 * sent: a product costs what it costs when the purchase is recorded.
 *
 * @param productId the product
 * @param quantity how many, at least 1
 */
@Schema(description = "A line of a purchase to record: a product and how many of it. The price is not sent: a product "
        + "costs what it costs when the purchase is recorded.")
public record PurchaseLine(
        @Schema(description = "The product") Long productId,
        @Schema(description = "How many, at least 1", minimum = "1") Integer quantity) {

    public static final JsonCodec<PurchaseLine> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, PurchaseLine value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("productId");
            Codecs.LONG.write(out, value.productId);
            out.name("quantity");
            Codecs.INTEGER.write(out, value.quantity);
            out.endObject();
        }

        @Override
        public PurchaseLine read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            Long productId = null;
            Integer quantity = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "productId" -> productId = Codecs.LONG.read(in);
                    case "quantity" -> quantity = Codecs.INTEGER.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new PurchaseLine(productId, quantity);
        }
    };

}
