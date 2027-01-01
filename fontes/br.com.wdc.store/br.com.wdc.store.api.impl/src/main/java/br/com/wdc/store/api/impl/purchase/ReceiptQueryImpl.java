package br.com.wdc.store.api.impl.purchase;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import java.util.ArrayList;
import java.util.Comparator;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiCall;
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
public final class ReceiptQueryImpl implements ApiCall<ReceiptQuery, Receipt> {

    /** The session's user, whatever the request says: the call is theirs. */
    private final long userId;

    private final PurchaseRepository purchases;

    public ReceiptQueryImpl(ApiContext context) {
        this.userId = context.requireUser()
                .userId();
        this.purchases = PurchaseRepository.BEAN.get();
    }

    @Override
    public Receipt run(ReceiptQuery action) {
        var found = this.purchases.fetch(new PurchaseCriteria()
                .withPurchaseId(action.purchaseId())
                .withUserId(this.userId)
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
        return new Purchase()
                .withBuyDate(PV.offsetDateTime)
                .withItems(PV.singletonList(new PurchaseItem()
                        .withId(PV.i64)
                        .withPrice(PV.f64)
                        .withAmount(PV.i32)
                        .withProduct(new Product()
                                .withName(PV.str)), new PurchaseItemCriteria())
                        .withLimit(PurchaseRepository.MAX_ITEMS));
    }

}
