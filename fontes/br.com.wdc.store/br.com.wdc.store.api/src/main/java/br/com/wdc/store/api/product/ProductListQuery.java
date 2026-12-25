package br.com.wdc.store.api.product;

import java.util.List;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionParam;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.ParamType;
import br.com.wdc.store.api.StoreApi;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;

/**
 * The products, by name, as the products panel lists them (without their descriptions).
 */
public final class ProductListQuery implements ApiAction<ProductListQuery.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param products the products
     * @param timing   how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(List<ProductItem> products, ApiTiming timing) {
    }

    private final Integer limit;

    public ProductListQuery() {
        this(null);
    }

    private ProductListQuery(Integer limit) {
        this.limit = limit;
    }

    /** How many at most. */
    public ProductListQuery withLimit(Integer limit) {
        return new ProductListQuery(limit);
    }

    public Integer limit() {
        return limit;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code GET /products}. */
    public static final class Contract extends ActionContract<ProductListQuery, List<ProductItem>, Outcome> {

        private final ActionParam<Integer> limit = query("limit", ParamType.INT,
                "At most this many, 1 to " + StoreApi.MAX_ROWS + "; " + StoreApi.MAX_ROWS + " when absent").atLeast(1)
                .atMost(StoreApi.MAX_ROWS);

        private Contract() {
            super(HttpMethod.GET, "/products", "product", "The products by name, without their descriptions",
                    ActionAnswer.listOf(ProductItem.CODEC, ProductItem.class));
        }

        @Override
        protected void write(ActionRequest request, ProductListQuery action) {
            request.set(limit, action.limit());
        }

        @Override
        protected ProductListQuery read(ActionRequest request) {
            return new ProductListQuery()
                    .withLimit(request.get(limit));
        }

        @Override
        protected Outcome outcome(ApiReply<List<ProductItem>> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

}
