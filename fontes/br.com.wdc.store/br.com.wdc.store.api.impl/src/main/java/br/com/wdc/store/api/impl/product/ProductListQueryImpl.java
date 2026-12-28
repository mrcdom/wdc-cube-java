package br.com.wdc.store.api.impl.product;

import java.util.List;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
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
        var limit = action.limit() == null ? RowCap.MAX_ROWS : action.limit();
        if (limit < 1 || limit > RowCap.MAX_ROWS) {
            throw new ApiException(Api.Error.INVALID_INPUT, "limit from 1 to " + RowCap.MAX_ROWS, Map.of());
        }
        // the list shows no description: the projection leaves it out
        return ProductRepository.BEAN.get()
                .fetch(new ProductCriteria()
                        .withProjection(AuxProductRows.projection()
                                .withDescription(null))
                        .withOrderBy(ProductCriteria.OrderBy.NAME_A_TO_Z), 0, limit)
                .stream()
                .map(AuxProductRows::of)
                .toList();
    }

}
