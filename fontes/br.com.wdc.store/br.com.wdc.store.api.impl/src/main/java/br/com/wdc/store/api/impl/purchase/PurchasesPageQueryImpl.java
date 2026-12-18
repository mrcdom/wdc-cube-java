package br.com.wdc.store.api.impl.purchase;

import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.domain.projection.ProjectionValues;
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
public final class PurchasesPageQueryImpl implements ApiImpl<PurchasesPageQuery, PurchasePage> {

    @Override
    public PurchasePage run(PurchasesPageQuery action, ApiContext context) {
        var userId = context.requireUser().userId();
        var page = action.page() == null ? 0 : action.page();
        var pageSize = action.pageSize() == null ? 10 : action.pageSize();
        if (page < 0 || pageSize < 1 || pageSize > RowCap.MAX_ROWS) {
            throw new ApiException(Api.Error.INVALID_INPUT, "page from 0, pageSize from 1 to " + RowCap.MAX_ROWS,
                    Map.of());
        }
        var result = PurchaseRepository.BEAN.get()
                .fetchPage(new PurchaseCriteria()
                        .withUserId(userId)
                        .withProjection(projection())
                        .withOrderBy(OrderBy.MOST_RECENT_PURCHASE_FIRST), page, pageSize);
        var items = result.items()
                .stream()
                .map(PurchasesPageQueryImpl::summaryOf)
                .toList();
        return new PurchasePage(items, result.page(), result.totalPages(), (long) result.totalItems());
    }

    private static Purchase projection() {
        var pv = ProjectionValues.INSTANCE;
        return new Purchase()
                .withId(pv.i64)
                .withBuyDate(pv.offsetDateTime)
                .withItems(pv.singletonList(new PurchaseItem()
                        .withPrice(pv.f64)
                        .withAmount(pv.i32)
                        .withProduct(new Product()
                                .withName(pv.str)), new PurchaseItemCriteria())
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
