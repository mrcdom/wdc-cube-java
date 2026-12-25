package br.com.wdc.store.api.impl.product;

import br.com.wdc.framework.api.server.ApiRegistry;

/** The implementation of each action of the products subject; {@code StoreApiImpls} registers them all. */
public final class ProductApiImpls {

    private ProductApiImpls() {
        // prevent instantiation
    }

    /** Registers each action of the subject with its implementation. A new action of the subject goes here. */
    public static ApiRegistry register(ApiRegistry registry) {
        return registry
                .register(br.com.wdc.store.api.product.ProductListQuery.CONTRACT, new ProductListQueryImpl())
                .register(br.com.wdc.store.api.product.ProductQuery.CONTRACT, new ProductQueryImpl())
                .register(br.com.wdc.store.api.product.ProductPricesQuery.CONTRACT, new ProductPricesQueryImpl())
                .register(br.com.wdc.store.api.product.ProductPriceUpdate.CONTRACT, new ProductPriceUpdateImpl())
                .register(br.com.wdc.store.api.product.ProductImageUpdate.CONTRACT, new ProductImageUpdateImpl());
    }

}
