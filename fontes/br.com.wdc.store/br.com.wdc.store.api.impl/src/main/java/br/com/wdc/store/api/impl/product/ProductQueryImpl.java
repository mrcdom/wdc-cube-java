package br.com.wdc.store.api.impl.product;


import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.domain.product.ProductRepository;

/** The catalog is for every signed-in user. */
public final class ProductQueryImpl implements ApiCall<ProductQuery, ProductItem> {

    private final ProductRepository products;

    public ProductQueryImpl(ApiContext context) {
        this.products = ProductRepository.BEAN.get();
    }

    @Override
    public ProductItem run(ProductQuery action) {
        var product = this.products.fetchById(action.productId(), AuxProductRows.projection());
        if (product == null) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        return AuxProductRows.of(product);
    }

}
