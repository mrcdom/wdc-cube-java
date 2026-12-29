package br.com.wdc.store.api.impl.product;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.domain.product.Product;

/** The product subject's mapping: what of a product the actions read, and the {@link ProductItem} it becomes. */
final class AuxProductRows {

    private AuxProductRows() {
        // prevent instantiation
    }

    /** The fields a {@link ProductItem} takes. */
    static Product projection() {
        return new Product()
                .withId(PV.i64)
                .withName(PV.str)
                .withPrice(PV.f64)
                .withDescription(PV.str);
    }

    static ProductItem of(Product product) {
        return new ProductItem(product.id(), product.name(), product.price(), product.description());
    }

}
