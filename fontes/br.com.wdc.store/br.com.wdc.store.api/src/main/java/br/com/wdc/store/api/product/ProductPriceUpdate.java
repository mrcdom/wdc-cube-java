package br.com.wdc.store.api.product;

import java.util.Set;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Changes the price of a product. Only a user with one of {@link #ROLES} may: any other is refused with
 * {@code api.FORBIDDEN}.
 */
public final class ProductPriceUpdate implements ApiAction<ProductPriceUpdate.Outcome> {

    /** The roles that may change a price: a user holding any of them may. */
    public static final Set<String> ROLES = Set.of("ADMIN", "MANAGER");

    /** The highest price a product may have, in US dollars. */
    public static final double MAX_PRICE = 1_000_000.0;

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param product the product, with its new price
     * @param timing  how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ProductItem product, ApiTiming timing) {
    }

    private final Long productId;
    private final Double price;

    public ProductPriceUpdate() {
        this(null, null);
    }

    private ProductPriceUpdate(Long productId, Double price) {
        this.productId = productId;
        this.price = price;
    }

    /** The product. */
    public ProductPriceUpdate withProductId(Long productId) {
        return new ProductPriceUpdate(productId, price);
    }

    public Long productId() {
        return productId;
    }

    /** The new price, in US dollars. */
    public ProductPriceUpdate withPrice(Double price) {
        return new ProductPriceUpdate(productId, price);
    }

    public Double price() {
        return price;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code PUT /products/{productId}/price}. */
    public static final class Contract extends ActionContract<ProductPriceUpdate, ProductItem, Outcome> {

        private final ActionParam<Long> productId = path("productId", ParamType.LONG, "The product");
        private final ActionBody<NewPrice> price = body(NewPrice.CODEC, NewPrice.class, "The new price");

        private Contract() {
            super(HttpMethod.PUT, "/products/{productId}/price", "product",
                    "Changes the price of a product (roles ADMIN or MANAGER)",
                    ActionAnswer.of(ProductItem.CODEC, ProductItem.class), Api.Error.FORBIDDEN,
                    ProductStructs.Error.NOT_FOUND, ProductStructs.Error.INVALID_PRICE);
        }

        @Override
        protected void write(ActionRequest request, ProductPriceUpdate action) {
            request.set(productId, action.productId());
            request.setBody(price, new NewPrice(action.price()));
        }

        @Override
        protected ProductPriceUpdate read(ActionRequest request) {
            return new ProductPriceUpdate()
                    .withProductId(request.get(productId))
                    .withPrice(request.body(price)
                            .price());
        }

        @Override
        protected Outcome outcome(ApiReply<ProductItem> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

    /**
     * A product's new price.
     *
     * @param price in US dollars: more than zero, at most {@link ProductPriceUpdate#MAX_PRICE}, in whole cents
     */
    @Schema(description = "A product's new price.")
    public record NewPrice(
            @Schema(description = "In US dollars: more than zero, at most 1000000, in whole cents", minimum = "0.01",
                    maximum = "1000000") Double price) {

        public static final JsonCodec<NewPrice> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, NewPrice value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("price");
                Codecs.DOUBLE.write(out, value.price);
                out.endObject();
            }

            @Override
            public NewPrice read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                Double price = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "price" -> price = Codecs.DOUBLE.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new NewPrice(price);
            }
        };

    }

}
