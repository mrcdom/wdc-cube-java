package br.com.wdc.store.api.impl.product;

import java.util.List;

import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.domain.repository.RowCap;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.api.product.ProductListQuery;
import br.com.wdc.store.domain.product.ProductCriteria;
import br.com.wdc.store.domain.product.ProductRepository;

/** The catalog is for every signed-in user. */
public final class ProductListQueryImpl implements ApiImpl<ProductListQuery, List<ProductItem>> {

    @Override
    public List<ProductItem> run(ProductListQuery action, ApiContext context) {
        var limit = action.limit() == null ? RowCap.MAX_ROWS : Math.max(0, Math.min(action.limit(), RowCap.MAX_ROWS));
        var criteria = new ProductCriteria()
                .withProjection(ProductItems.projection())
                .withOrderBy(ProductCriteria.OrderBy.NAME_A_TO_Z);
        criteria.projection()
                .withDescription(null);
        return ProductRepository.BEAN.get()
                .fetch(criteria, 0, limit)
                .stream()
                .map(ProductItems::of)
                .toList();
    }

}
