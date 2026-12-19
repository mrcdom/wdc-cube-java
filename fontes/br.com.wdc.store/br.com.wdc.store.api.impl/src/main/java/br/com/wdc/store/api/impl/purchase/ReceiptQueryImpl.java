package br.com.wdc.store.api.impl.purchase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiImpl;
import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.store.api.purchase.PurchaseStructs;
import br.com.wdc.store.api.purchase.ReceiptQuery.Receipt;
import br.com.wdc.store.api.purchase.ReceiptQuery.ReceiptLine;
import br.com.wdc.store.api.purchase.ReceiptQuery;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.purchase.Purchase;
import br.com.wdc.store.domain.purchase.PurchaseCriteria;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItem;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemCriteria;

/** A signed-in user reads the receipts of their own purchases: another's is as if it did not exist. */
public final class ReceiptQueryImpl implements ApiImpl<ReceiptQuery, Receipt> {

    @Override
    public Receipt run(ReceiptQuery action, ApiContext context) {
        var userId = context.requireUser().userId();
        if (action.purchaseId() == null) {
            throw new ApiException(Api.Error.INVALID_INPUT, "purchaseId is required", Map.of());
        }
        var found = PurchaseRepository.BEAN.get()
                .fetch(new PurchaseCriteria()
                        .withPurchaseId(action.purchaseId())
                        .withUserId(userId)
                        .withProjection(projection()), 0, 1);
        if (found.isEmpty()) {
            throw new ApiException(PurchaseStructs.Error.NOT_FOUND);
        }
        var purchase = found.get(0);
        var lines = new ArrayList<ReceiptLine>();
        var total = 0.0;
        if (purchase.items() != null) {
            for (var item : purchase.items()) {
                var amount = item.amount() != null ? item.amount() : 0;
                if (item.price() != null) {
                    total += item.price() * amount;
                }
                lines.add(new ReceiptLine(item.id(), item.product() == null ? null : item.product().name(),
                        item.price(), amount));
            }
        }
        lines.sort(Comparator.comparing(ReceiptLine::id, Comparator.nullsLast(Comparator.naturalOrder())));
        var date = purchase.buyDate() == null ? null : purchase.buyDate().toInstant().toEpochMilli();
        return new Receipt(action.purchaseId(), date, lines, total);
    }

    private static Purchase projection() {
        var pv = ProjectionValues.INSTANCE;
        return new Purchase()
                .withBuyDate(pv.offsetDateTime)
                .withItems(pv.singletonList(new PurchaseItem()
                        .withId(pv.i64)
                        .withPrice(pv.f64)
                        .withAmount(pv.i32)
                        .withProduct(new Product()
                                .withName(pv.str)), new PurchaseItemCriteria())
                        .withLimit(PurchaseRepository.MAX_ITEMS));
    }

}
