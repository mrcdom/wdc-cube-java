package br.com.wdc.store.api.impl.product;


import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.domain.product.ProductRepository;

/** The catalog is for every signed-in user. */
public final class ProductQueryImpl implements ApiImpl<ProductQuery, ProductItem> {

    @Override
    public ProductItem run(ProductQuery action, ApiContext context) {
        var product = ProductRepository.BEAN.get().fetchById(action.productId(), AuxProductRows.projection());
        if (product == null) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        return AuxProductRows.of(product);
    }

}
