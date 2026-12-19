package br.com.wdc.store.api.impl.product;

import java.math.BigDecimal;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.product.ProductRepository;

/**
 * Changes a product's price, for a user holding one of {@link ProductPriceUpdate#ROLES}. The role is checked first, so
 * a user who may not change prices learns nothing about the product either.
 */
public final class ProductPriceUpdateImpl implements ApiImpl<ProductPriceUpdate, ProductItem> {

    @Override
    public ProductItem run(ProductPriceUpdate action, ApiContext context) {
        context.requireRole(ProductPriceUpdate.ROLES);

        if (action.productId() == null) {
            throw new ApiException(Api.Error.INVALID_INPUT, "productId is required", Map.of());
        }
        if (!isValid(action.price())) {
            throw new ApiException(ProductStructs.Error.INVALID_PRICE);
        }

        var repository = ProductRepository.BEAN.get();
        if (repository.fetchById(action.productId(), ProductItems.projection()) == null) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }
        repository.update(new Product()
                .withId(action.productId())
                .withPrice(action.price()), null, new Product()
                        .withPrice(ProjectionValues.INSTANCE.f64));

        return ProductItems.of(repository.fetchById(action.productId(), ProductItems.projection()));
    }

    /** More than zero, at most the highest price, in whole cents. */
    static boolean isValid(Double price) {
        if (price == null || !Double.isFinite(price) || price <= 0 || price > ProductPriceUpdate.MAX_PRICE) {
            return false;
        }
        return BigDecimal.valueOf(price).stripTrailingZeros().scale() <= 2;
    }

}
