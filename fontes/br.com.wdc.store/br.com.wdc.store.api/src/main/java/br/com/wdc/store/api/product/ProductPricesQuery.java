package br.com.wdc.store.api.product;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What the products cost now; one that does not exist is left out.
 */
public class ProductPricesQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ProductPricesQuery, List<ProductPrice>>> RUN = new AtomicReference<>(
            ProductPricesQuery::remote);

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
    public List<ProductPrice> run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static List<ProductPrice> remote(ProductPricesQuery action, ApiSession session) {
        return HttpCall.current().get("/products/prices")
                .query("productId", action.productId)
                .call(session, Codecs.listOf(ProductPrice.CODEC));
    }

}
