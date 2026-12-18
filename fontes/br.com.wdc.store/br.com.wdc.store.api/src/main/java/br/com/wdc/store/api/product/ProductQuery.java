package br.com.wdc.store.api.product;

import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A product, with its description.
 */
public class ProductQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ProductQuery, Outcome>> RUN = new AtomicReference<>(
            ProductQuery::remote);

    /**
     * What it answers.
     *
     * @param product the product
     * @param timing  how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ProductItem product, ApiTiming timing) {
    }

    @Schema(description = "The product")
    private Long productId;

    /** The product. */
    public ProductQuery withProductId(Long productId) {
        this.productId = productId;
        return this;
    }

    public Long productId() {
        return productId;
    }

    @Operation(summary = "Reads a product")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ProductQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/products/{productId}")
                .path("productId", action.productId)
                .errors(ProductStructs.Error.NOT_FOUND)
                .call(session, ProductItem.CODEC);
        return new Outcome(reply.body(), reply.timing());
    }

}
