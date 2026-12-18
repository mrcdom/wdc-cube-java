package br.com.wdc.store.api.impl.purchase;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.store.api.impl.product.ProductPricesQueryImpl;
import br.com.wdc.store.api.product.ProductPricesQuery.ProductPrice;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.purchase.PurchaseStructs;
import br.com.wdc.store.api.purchase.PurchaseCreate.PurchaseLine;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.purchase.Purchase;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItem;
import br.com.wdc.store.domain.user.User;

/**
 * A signed-in user buys for themselves: the buyer is the user of the session, never one the request names. The
 * purchase and its items are recorded in the one transaction of the call.
 */
public final class PurchaseCreateImpl implements ApiImpl<PurchaseCreate, Long> {

    @Override
    public Long run(PurchaseCreate action, ApiContext context) {
        var userId = context.requireUser().userId();
        List<PurchaseLine> lines = action.lines() == null ? List.of() : action.lines();
        if (lines.isEmpty() || lines.size() > PurchaseRepository.MAX_ITEMS) {
            throw new ApiException(PurchaseStructs.Error.INVALID_ITEM);
        }
        var productIds = new LinkedHashSet<Long>();
        for (var line : lines) {
            if (line == null || line.productId() == null || line.quantity() == null || line.quantity() < 1) {
                throw new ApiException(PurchaseStructs.Error.INVALID_ITEM);
            }
            productIds.add(line.productId());
        }
        var existing = ProductPricesQueryImpl.pricesOf(productIds)
                .stream()
                .map(ProductPrice::productId)
                .toList();
        if (!existing.containsAll(productIds)) {
            throw new ApiException(PurchaseStructs.Error.PRODUCT_NOT_FOUND);
        }

        // No date and no prices: a purchase is dated when it is recorded, and each item costs what its product costs
        // then — both decided by the repository, not by the request.
        var purchase = new Purchase()
                .withUser(new User()
                        .withId(userId))
                .withItems(new ArrayList<>());
        for (var line : lines) {
            purchase.items()
                    .add(new PurchaseItem()
                            .withProduct(new Product()
                                    .withId(line.productId()))
                            .withAmount(line.quantity()));
        }
        if (!PurchaseRepository.BEAN.get().insert(purchase)) {
            throw new IllegalStateException("The purchase was not recorded");
        }
        return purchase.id();
    }

}
