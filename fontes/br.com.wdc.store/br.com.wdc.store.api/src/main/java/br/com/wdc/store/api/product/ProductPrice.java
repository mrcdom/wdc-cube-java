package br.com.wdc.store.api.product;

import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What a product costs now.
 *
 * @param productId the product
 * @param price its price, in US dollars
 */
@Schema(description = "What a product costs now.")
public record ProductPrice(
        @Schema(description = "The product") Long productId,
        @Schema(description = "Its price, in US dollars") Double price) {

    public static final JsonCodec<ProductPrice> CODEC = new JsonCodec<>() {
        @Override
        public void write(ExtensibleObjectOutput out, ProductPrice value) {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginObject();
            out.name("productId");
            Codecs.LONG.write(out, value.productId);
            out.name("price");
            Codecs.DOUBLE.write(out, value.price);
            out.endObject();
        }

        @Override
        public ProductPrice read(ExtensibleObjectInput in) {
            if (Codecs.isNull(in)) {
                return null;
            }
            Long productId = null;
            Double price = null;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "productId" -> productId = Codecs.LONG.read(in);
                    case "price" -> price = Codecs.DOUBLE.read(in);
                    default -> in.skipValue();
                }
            }
            in.endObject();
            return new ProductPrice(productId, price);
        }
    };

}
