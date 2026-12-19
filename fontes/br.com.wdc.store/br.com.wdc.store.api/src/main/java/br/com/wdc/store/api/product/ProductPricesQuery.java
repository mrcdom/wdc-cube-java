package br.com.wdc.store.api.product;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What the products cost now; one that does not exist is left out.
 */
public class ProductPricesQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ProductPricesQuery, Outcome>> RUN = new AtomicReference<>(
            ProductPricesQuery::remote);

    /**
     * What it answers.
     *
     * @param prices the price of each product asked for
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(List<ProductPrice> prices, ApiTiming timing) {
    }

    @Schema(description = "The products")
    private List<Long> productId = List.of();

    /** The products. */
    public ProductPricesQuery withProductId(List<Long> productId) {
        this.productId = productId;
        return this;
    }

    public List<Long> productId() {
        return productId;
    }

    @Operation(summary = "Reads what products cost now")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ProductPricesQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/products/prices")
                .query("productId", action.productId)
                .call(session, Codecs.listOf(ProductPrice.CODEC));
        return new Outcome(reply.body(), reply.timing());
    }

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
}
