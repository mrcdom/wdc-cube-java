package br.com.wdc.store.api.impl.product;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import java.math.BigDecimal;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.product.ProductRepository;

/**
 * Changes a product's price, for a user holding one of {@link ProductPriceUpdate#ROLES}. The role is checked first, so
 * a user who may not change prices learns nothing about the product either.
 */
public final class ProductPriceUpdateImpl implements ApiCall<ProductPriceUpdate, ProductItem> {

    private final ApiContext context;

    private final ProductRepository products;

    public ProductPriceUpdateImpl(ApiContext context) {
        this.context = context;
        this.products = ProductRepository.BEAN.get();
    }

    @Override
    public ProductItem run(ProductPriceUpdate action) {
        this.context.requireRole(ProductPriceUpdate.ROLES);
        if (!isValid(action.price())) {
            throw new ApiException(ProductStructs.Error.INVALID_PRICE);
        }

        // one statement: no row changed is a product that does not exist
        var changed = this.products.update(new Product()
                .withId(action.productId())
                .withPrice(action.price()), null, new Product()
                        .withPrice(PV.f64));
        if (!changed) {
            throw new ApiException(ProductStructs.Error.NOT_FOUND);
        }

        return AuxProductRows.of(this.products.fetchById(action.productId(), AuxProductRows.projection()));
    }

    /** More than zero, at most the highest price, in whole cents. */
    static boolean isValid(Double price) {
        if (price == null || !Double.isFinite(price) || price <= 0 || price > ProductPriceUpdate.MAX_PRICE) {
            return false;
        }
        return BigDecimal.valueOf(price).stripTrailingZeros().scale() <= 2;
    }

}
