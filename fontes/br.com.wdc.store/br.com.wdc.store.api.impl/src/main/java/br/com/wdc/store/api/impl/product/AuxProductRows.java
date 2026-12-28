package br.com.wdc.store.api.impl.product;

import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.domain.product.Product;

/** The product subject's mapping: what of a product the actions read, and the {@link ProductItem} it becomes. */
final class AuxProductRows {

    private AuxProductRows() {
        // prevent instantiation
    }

    /** The fields a {@link ProductItem} takes. */
    static Product projection() {
        var pv = ProjectionValues.INSTANCE;
        return new Product()
                .withId(pv.i64)
                .withName(pv.str)
                .withPrice(pv.f64)
                .withDescription(pv.str);
    }

    static ProductItem of(Product product) {
        return new ProductItem(product.id(), product.name(), product.price(), product.description());
    }

}
