package br.com.wdc.store.domain.purchase;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.domain.projection.ProjectionValues;
import br.com.wdc.framework.domain.repository.Repository;
import br.com.wdc.framework.domain.repository.RowCap;
import br.com.wdc.store.domain.user.User;

public interface PurchaseRepository extends Repository<Purchase, PurchaseCriteria, Long> {

    AtomicReference<PurchaseRepository> BEAN = new AtomicReference<>();

    /**
     * The most items of a purchase one projection asks for. Nothing bounds how many items a purchase has, so its items
     * are asked as a slice — {@code withLimit}, at most this, paged with {@code withOffset} — and a projection that asks
     * for them without a limit is refused.
     */
    int MAX_ITEMS = RowCap.MAX_ROWS;
    
    @Override
    default Purchase newProjection() {
        var pv = ProjectionValues.INSTANCE;

        return new Purchase()
                .withId(pv.i64)
                .withBuyDate(pv.offsetDateTime)
                .withUser(new User()
                        .withId(pv.i64));
    }

    /**
     * Lookup by key: a {@code PurchaseCriteria} with equality on the primary key, resolved by {@code fetch}.
     *
     * @param projection {@code null} projects {@link #newProjection()} — all the entity's shallow fields.
     * @return the entity, or {@code null} if there is no row with that key.
     */
    @Override
    default Purchase fetchById(Long purchaseId, Purchase projection) {
        if (purchaseId == null) {
            return null;
        }

        var found = fetch(new PurchaseCriteria()
                .withPurchaseId(purchaseId)
                .withProjection(projection != null ? projection : newProjection()), 0, 1);

        return found.isEmpty() ? null : found.get(0);
    }

    /**
     * The purchase the user's checkout {@code checkoutId} made, if it made one.
     *
     * @return the purchase's id; {@code null} when no purchase of the user has that checkout id
     */
    Long idOfCheckout(long userId, String checkoutId);

    /**
     * Records the purchase, with its items, as the one its user's checkout {@code checkoutId} made (the checkout id is
     * unique per user). When that checkout made a purchase meanwhile (the same checkout sent again, recorded by another
     * transaction while this one ran), it records nothing and answers that purchase.
     *
     * @return the id of the checkout's purchase: the one recorded here, or the one that was there
     */
    long insertForCheckout(Purchase purchase, String checkoutId);

}
