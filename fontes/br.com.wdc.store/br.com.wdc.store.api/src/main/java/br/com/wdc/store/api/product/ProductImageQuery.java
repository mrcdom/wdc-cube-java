package br.com.wdc.store.api.product;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.ParamType;

/**
 * The picture of a product, as PNG. Anyone may see it: it is answered without a session.
 */
public final class ProductImageQuery implements ApiAction<ProductImageQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param image  the image's bytes
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(byte[] image, ApiTiming timing) {
    }

    private final Long productId;

    public ProductImageQuery() {
        this(null);
    }

    private ProductImageQuery(Long productId) {
        this.productId = productId;
    }

    /** The product. */
    public ProductImageQuery withProductId(Long productId) {
        return new ProductImageQuery(productId);
    }

    public Long productId() {
        return productId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code GET /products/{productId}/image}, public. */
    public static final class Contract extends ActionContract<ProductImageQuery, byte[], Outcome> {

        private final ActionParam<Long> productId = path("productId", ParamType.LONG, "The product");

        private Contract() {
            super(HttpMethod.GET, "/products/{productId}/image", "product",
                    "A product's image, as its bytes (the image route serves it to a page)",
                    ActionAnswer.bytes(), ProductStructs.Error.NOT_FOUND);
            markPublic();
        }

        @Override
        protected void write(ActionRequest request, ProductImageQuery action) {
            request.set(productId, action.productId());
        }

        @Override
        protected ProductImageQuery read(ActionRequest request) {
            return new ProductImageQuery()
                    .withProductId(request.get(productId));
        }

        @Override
        protected Outcome outcome(ApiReply<byte[]> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
