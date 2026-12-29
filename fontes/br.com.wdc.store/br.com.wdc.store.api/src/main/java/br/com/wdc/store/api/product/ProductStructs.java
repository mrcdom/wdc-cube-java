package br.com.wdc.store.api.product;

import br.com.wdc.framework.api.ApiError;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.JsonField;
import br.com.wdc.framework.api.JsonRecord;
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
    @JsonRecord
    public record ProductItem(
            @Schema(description = "The product's id") Long id,
            @Schema(description = "The product's name") String name,
            @Schema(description = "What one unit costs now, in US dollars") Double price,
            @JsonField(omitNull = true)
            @Schema(description = "The product's description; absent in a list, and when it has none")
            String description) {

        public static final JsonCodec<ProductItem> CODEC = ProductStructsProductItemCodec.INSTANCE;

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
