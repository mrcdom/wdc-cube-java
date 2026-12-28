package br.com.wdc.store.api.impl.product;

import java.math.BigDecimal;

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
        if (!isValid(action.price())) {
            throw new ApiException(ProductStructs.Error.INVALID_PRICE);
        }

        var repository = ProductRepository.BEAN.get();
        // one statement: no row changed is a product that does not exist
        var changed = repository.update(new Product()
                .withId(action.productId())
                .withPrice(action.price()), null, new Product()
                        .withPrice(ProjectionValues.INSTANCE.f64));
        if (!changed) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }

        return AuxProductRows.of(repository.fetchById(action.productId(), AuxProductRows.projection()));
    }

    /** More than zero, at most the highest price, in whole cents. */
    static boolean isValid(Double price) {
        if (price == null || !Double.isFinite(price) || price <= 0 || price > ProductPriceUpdate.MAX_PRICE) {
            return false;
        }
        return BigDecimal.valueOf(price).stripTrailingZeros().scale() <= 2;
    }

}
