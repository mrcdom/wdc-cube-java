package br.com.wdc.store.api.impl.product;

import java.util.Map;

import br.com.wdc.framework.api.Api;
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
        if (action.productId() == null) {
            throw new ApiException(Api.Error.INVALID_INPUT, "productId is required", Map.of());
        }
        var product = ProductRepository.BEAN.get().fetchById(action.productId(), ProductItems.projection());
        if (product == null) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        return ProductItems.of(product);
    }

}
