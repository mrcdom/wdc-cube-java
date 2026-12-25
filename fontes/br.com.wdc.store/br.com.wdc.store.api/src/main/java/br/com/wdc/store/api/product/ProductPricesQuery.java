package br.com.wdc.store.api.product;

import java.util.List;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What the products cost now; one that does not exist is left out.
 */
public final class ProductPricesQuery implements ApiAction<ProductPricesQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param prices the price of each product asked for
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(List<ProductPrice> prices, ApiTiming timing) {
    }

    private final List<Long> productId;

    public ProductPricesQuery() {
        this(List.of());
    }

    private ProductPricesQuery(List<Long> productId) {
        this.productId = productId == null ? List.of() : List.copyOf(productId);
    }

    /** The products. */
    public ProductPricesQuery withProductId(List<Long> productId) {
        return new ProductPricesQuery(productId);
    }

    public List<Long> productId() {
        return productId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code GET /products/prices?productId=1&productId=2}. */
    public static final class Contract extends ActionContract<ProductPricesQuery, List<ProductPrice>, Outcome> {

        private final ActionParam<List<Long>> productId = queryList("productId", ParamType.LONG, "The products, once each: ?productId=1&productId=2");

        private Contract() {
            super(HttpMethod.GET, "/products/prices", "product",
                    "What the products cost now; a product that is not there left the catalog",
                    ActionAnswer.listOf(ProductPrice.CODEC, ProductPrice.class));
        }

        @Override
        protected void write(ActionRequest request, ProductPricesQuery action) {
            request.set(productId, action.productId());
        }

        @Override
        protected ProductPricesQuery read(ActionRequest request) {
            return new ProductPricesQuery()
                    .withProductId(request.get(productId));
        }

        @Override
        protected Outcome outcome(ApiReply<List<ProductPrice>> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

    /**
     * What a product costs now.
     *
     * @param productId the product
     * @param price its price, in US dollars
     */
    @Schema(description = "What one product costs now")
    public record ProductPrice(
            @Schema(description = "The product") Long productId,
            @Schema(description = "What one unit costs now, in US dollars") Double price) {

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
}
