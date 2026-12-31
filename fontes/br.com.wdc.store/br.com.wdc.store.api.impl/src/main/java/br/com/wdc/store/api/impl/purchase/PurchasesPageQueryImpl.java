package br.com.wdc.store.api.impl.purchase;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.domain.repository.RowCap;
import br.com.wdc.store.api.purchase.PurchasesPageQuery.PurchasePage;
import br.com.wdc.store.api.purchase.PurchasesPageQuery.PurchaseSummary;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.purchase.Purchase;
import br.com.wdc.store.domain.purchase.PurchaseCriteria;
import br.com.wdc.store.domain.purchase.PurchaseCriteria.OrderBy;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItem;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemCriteria;

/** A signed-in user sees their own purchases, and no one else's. */
public final class PurchasesPageQueryImpl implements ApiCall<PurchasesPageQuery, PurchasePage> {

    /** The session's user, whatever the request says: the call is theirs. */
    private final long userId;

    private final PurchaseRepository purchases;

    public PurchasesPageQueryImpl(ApiContext context) {
        this.userId = context.requireUser()
                .userId();
        this.purchases = PurchaseRepository.BEAN.get();
    }

    @Override
    public PurchasePage run(PurchasesPageQuery action) {
        var page = action.page() == null ? 1 : action.page();
        var pageSize = action.pageSize() == null ? 10 : action.pageSize();
        if (page < 1 || pageSize < 1 || pageSize > RowCap.MAX_ROWS) {
            throw new ApiException(Api.Error.INVALID_INPUT, "page from 1, pageSize from 1 to " + RowCap.MAX_ROWS,
                    Map.of());
        }
        var result = this.purchases.fetchPage(new PurchaseCriteria()
                .withUserId(this.userId)
                .withProjection(projection())
                .withOrderBy(OrderBy.MOST_RECENT_PURCHASE_FIRST), page - 1, pageSize); // the repository counts from 0
        var items = result.items()
                .stream()
                .map(PurchasesPageQueryImpl::summaryOf)
                .toList();
        return new PurchasePage(items, result.page() + 1, result.totalPages(), result.totalItems());
    }

    private static Purchase projection() {
        return new Purchase()
                .withId(PV.i64)
                .withBuyDate(PV.offsetDateTime)
                .withItems(PV.singletonList(new PurchaseItem()
                        .withPrice(PV.f64)
                        .withAmount(PV.i32)
                        .withProduct(new Product()
                                .withName(PV.str)), new PurchaseItemCriteria())
                        .withLimit(PurchaseRepository.MAX_ITEMS));
    }

    private static PurchaseSummary summaryOf(Purchase purchase) {
        var names = new ArrayList<String>();
        var total = 0.0;
        for (var item : Optional.ofNullable(purchase.items()).orElse(java.util.List.of())) {
            total += Optional.ofNullable(item.price()).orElse(0.0) * Optional.ofNullable(item.amount()).orElse(0);
            if (item.product() != null && item.product().name() != null && !item.product().name().isBlank()) {
                names.add(item.product().name());
            }
        }
        var date = purchase.buyDate() == null ? null : purchase.buyDate().toInstant().toEpochMilli();
        return new PurchaseSummary(purchase.id(), date, total, names);
    }

}
