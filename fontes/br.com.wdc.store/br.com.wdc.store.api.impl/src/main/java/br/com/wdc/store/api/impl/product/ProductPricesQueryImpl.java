package br.com.wdc.store.api.impl.product;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.domain.repository.RowCap;
import br.com.wdc.store.api.product.ProductPricesQuery.ProductPrice;
import br.com.wdc.store.api.product.ProductPricesQuery;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.product.ProductCriteria;
import br.com.wdc.store.domain.product.ProductRepository;

/** The catalog is for every signed-in user. */
public final class ProductPricesQueryImpl implements ApiCall<ProductPricesQuery, List<ProductPrice>> {

    public ProductPricesQueryImpl(ApiContext context) {
        // nothing of the call to keep: the prices are the same for every user
    }

    @Override
    public List<ProductPrice> run(ProductPricesQuery action) {
        var ids = new LinkedHashSet<Long>();
        for (var id : action.productId()) {
            if (id != null) {
                ids.add(id);
            }
        }
        if (ids.size() > RowCap.MAX_ROWS) {
            throw new ApiException(Api.Error.INVALID_INPUT, "At most " + RowCap.MAX_ROWS + " products", Map.of());
        }
        return pricesOf(ids);
    }

    /** What the products cost now; one that does not exist is left out. */
    private static List<ProductPrice> pricesOf(java.util.Collection<Long> ids) {
        var prices = new ArrayList<ProductPrice>();
        if (ids.isEmpty()) {
            return prices;
        }
        var criteria = new ProductCriteria()
                .withProjection(new Product()
                        .withId(PV.i64)
                        .withPrice(PV.f64))
                .withProductId(productId -> productId.in(List.copyOf(ids)));
        for (var product : ProductRepository.BEAN.get().fetch(criteria, 0, ids.size())) {
            if (product.id() != null && product.price() != null) {
                prices.add(new ProductPrice(product.id(), product.price()));
            }
        }
        return prices;
    }

}
