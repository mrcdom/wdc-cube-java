package br.com.wdc.store.api.product;

import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/** What more than one action on products uses: the structures they share, and the failures they answer. */
public final class ProductStructs {

    private ProductStructs() {
    }

    /**
     * A product as the screens show it.
     *
     * @param id the product
     * @param name its name
     * @param price its price, in US dollars
     * @param description its description; {@code null}, and absent from the message, in a list and when it has none
     */
    @Schema(description = "A product as a screen shows it")
    public record ProductItem(
            @Schema(description = "The product's id") Long id,
            @Schema(description = "The product's name") String name,
            @Schema(description = "What one unit costs now, in US dollars") Double price,
            @Schema(description = "The product's description; absent in a list, and when it has none")
            String description) {

        public static final JsonCodec<ProductItem> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, ProductItem value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("id");
                Codecs.LONG.write(out, value.id);
                out.name("name");
                Codecs.STRING.write(out, value.name);
                out.name("price");
                Codecs.DOUBLE.write(out, value.price);
                if (value.description != null) {
                    out.name("description");
                    Codecs.STRING.write(out, value.description);
                }
                out.endObject();
            }

            @Override
            public ProductItem read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Long id = null;
                String name = null;
                Double price = null;
                String description = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "id" -> id = Codecs.LONG.read(in);
                        case "name" -> name = Codecs.STRING.read(in);
                        case "price" -> price = Codecs.DOUBLE.read(in);
                        case "description" -> description = Codecs.STRING.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new ProductItem(id, name, price, description);
            }
        };

    }

    /** The failures of the actions on products. */
    public enum Error implements ApiError {

        /** No such product. */
        NOT_FOUND(404, "No such product."),

        /** A price that is missing, not more than zero, above the highest one, or with a fraction of a cent. */
        INVALID_PRICE(400, "The price must be more than zero, at most one million dollars, in whole cents."),

        /** An image that is missing, larger than the largest one, or not a PNG or a JPEG. */
        INVALID_IMAGE(400, "The image must be a PNG or a JPEG of at most 2 MB.");

        private final int status;
        private final String message;

        Error(int status, String message) {
            this.status = status;
            this.message = message;
        }

        @Override
        public String subject() {
            return "product";
        }

        @Override
        public int status() {
            return status;
        }

        @Override
        public String message() {
            return message;
        }

    }
}
