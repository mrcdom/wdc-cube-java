package br.com.wdc.store.api.product;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The picture of a product, as PNG.
 */
public class ProductImageQuery {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<ProductImageQuery, byte[]>> RUN = new AtomicReference<>(
            ProductImageQuery::remote);

    @Schema(description = "The product")
    private Long productId;

    /** The product. */
    public ProductImageQuery withProductId(Long productId) {
        this.productId = productId;
        return this;
    }

    public Long productId() {
        return productId;
    }

    @Operation(summary = "Reads the picture of a product")
    @Public
    public byte[] run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static byte[] remote(ProductImageQuery action, ApiSession session) {
        return HttpCall.current().get("/products/{productId}/image")
                .path("productId", action.productId)
                .errors(ProductStructs.Error.NOT_FOUND)
                .call(session, Codecs.BYTES);
    }

}
