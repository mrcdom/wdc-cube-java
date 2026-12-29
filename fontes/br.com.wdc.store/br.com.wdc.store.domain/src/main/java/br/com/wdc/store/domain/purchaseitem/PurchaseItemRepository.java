package br.com.wdc.store.domain.purchaseitem;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.domain.repository.Repository;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.purchase.Purchase;

public interface PurchaseItemRepository extends Repository<PurchaseItem, PurchaseItemCriteria, Long> {

    AtomicReference<PurchaseItemRepository> BEAN = new AtomicReference<>();

    @Override
    default PurchaseItem newProjection() {
        return new PurchaseItem()
                .withId(PV.i64)
                .withAmount(PV.i32)
                .withPrice(PV.f64)
                .withPurchase(new Purchase()
                        .withId(PV.i64))
                .withProduct(new Product()
                        .withId(PV.i64));
    }

    /**
     * Lookup by key: a {@code PurchaseItemCriteria} with equality on the primary key, resolved by {@code fetch}.
     *
     * @param projection {@code null} projects {@link #newProjection()} — all the entity's shallow fields.
     * @return the entity, or {@code null} if there is no row with that key.
     */
    @Override
    default PurchaseItem fetchById(Long purchaseItemId, PurchaseItem projection) {
        if (purchaseItemId == null) {
            return null;
        }

        var found = fetch(new PurchaseItemCriteria()
                .withPurchaseItemId(purchaseItemId)
                .withProjection(projection != null ? projection : newProjection()), 0, 1);

        return found.isEmpty() ? null : found.get(0);
    }

}
