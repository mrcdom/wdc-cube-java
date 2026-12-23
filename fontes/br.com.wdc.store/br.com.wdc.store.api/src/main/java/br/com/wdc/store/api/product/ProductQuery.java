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
import br.com.wdc.store.api.product.ProductStructs.ProductItem;

/**
 * A product, with its description.
 */
public final class ProductQuery implements ApiAction<ProductQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param product the product
     * @param timing  how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ProductItem product, ApiTiming timing) {
    }

    private final Long productId;

    public ProductQuery() {
        this(null);
    }

    private ProductQuery(Long productId) {
        this.productId = productId;
    }

    /** The product. */
    public ProductQuery withProductId(Long productId) {
        return new ProductQuery(productId);
    }

    public Long productId() {
        return productId;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code GET /products/{productId}}. */
    public static final class Contract extends ActionContract<ProductQuery, ProductItem, Outcome> {

        private final ActionParam<Long> productId = path("productId", ParamType.LONG, "The product");

        private Contract() {
            super(HttpMethod.GET, "/products/{productId}", "product", "One product, with its description",
                    ActionAnswer.of(ProductItem.CODEC, ProductItem.class), ProductStructs.Error.NOT_FOUND);
        }

        @Override
        protected void write(ActionRequest request, ProductQuery action) {
            request.set(productId, action.productId());
        }

        @Override
        protected ProductQuery read(ActionRequest request) {
            return new ProductQuery()
                    .withProductId(request.get(productId));
        }

        @Override
        protected Outcome outcome(ApiReply<ProductItem> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
