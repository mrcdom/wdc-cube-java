package br.com.wdc.store.api.product;

import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The products, by name, as the products panel lists them (without their descriptions).
 */
public class ProductListQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ProductListQuery, Outcome>> RUN = new AtomicReference<>(
            ProductListQuery::remote);

    /**
     * What it answers.
     *
     * @param products the products
     * @param timing   how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(List<ProductItem> products, ApiTiming timing) {
    }

    @Schema(description = "How many products at most")
    private Integer limit;

    /** How many at most. */
    public ProductListQuery withLimit(Integer limit) {
        this.limit = limit;
        return this;
    }

    public Integer limit() {
        return limit;
    }

    @Operation(summary = "Lists the products by name")
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(ProductListQuery action, ApiSession session) {
        var reply = HttpCall.current().get("/products")
                .query("limit", action.limit)
                .call(session, Codecs.listOf(ProductItem.CODEC));
        return new Outcome(reply.body(), reply.timing());
    }

}
