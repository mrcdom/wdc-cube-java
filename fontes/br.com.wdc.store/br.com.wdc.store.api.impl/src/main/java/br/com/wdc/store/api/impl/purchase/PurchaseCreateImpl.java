package br.com.wdc.store.api.impl.purchase;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.purchase.PurchaseCreate.Checkout;
import br.com.wdc.store.api.purchase.PurchaseCreate.PurchaseLine;
import br.com.wdc.store.api.purchase.PurchaseStructs;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.product.ProductCriteria;
import br.com.wdc.store.domain.product.ProductRepository;
import br.com.wdc.store.domain.purchase.Purchase;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItem;
import br.com.wdc.store.domain.user.User;

/**
 * A signed-in user buys for themselves: the buyer is the user of the session, never one the request names. The
 * purchase and its items are recorded in the one transaction of the call, under the checkout id the client gave
 * them: a checkout sent again answers the purchase it already made.
 */
public final class PurchaseCreateImpl implements ApiCall<PurchaseCreate, Long> {

    private static final Pattern CHECKOUT_ID = Pattern.compile(Checkout.ID);

    /** The session's user, whatever the request says: the call is theirs. */
    private final long userId;

    private final PurchaseRepository purchases;

    private final ProductRepository products;

    public PurchaseCreateImpl(ApiContext context) {
        this.userId = context.requireUser()
                .userId();
        this.purchases = PurchaseRepository.BEAN.get();
        this.products = ProductRepository.BEAN.get();
    }

    @Override
    public Long run(PurchaseCreate action) {
        var checkoutId = action.checkoutId();
        if (!CHECKOUT_ID.matcher(checkoutId).matches()) {
            throw new ApiException(Api.Error.INVALID_INPUT, "checkoutId is 1 to 64 letters, digits, '-' or '_'",
                    Map.of());
        }
        // the same checkout again (its answer was lost): the purchase it made, and nothing bought twice
        var made = this.purchases.idOfCheckout(this.userId, checkoutId);
        if (made != null) {
            return made;
        }
        List<PurchaseLine> lines = action.lines() == null ? List.of() : action.lines();
        if (lines.isEmpty() || lines.size() > PurchaseRepository.MAX_ITEMS) {
            throw new ApiException(PurchaseStructs.Error.INVALID_ITEM);
        }
        var productIds = new LinkedHashSet<Long>();
        for (var line : lines) {
            // a line without its fields is a request malformed, refused as the codec refuses it over REST
            Codecs.required(line, "lines", "the checkout");
            Codecs.required(line.productId(), "productId", PurchaseLine.WHAT);
            if (Codecs.required(line.quantity(), "quantity", PurchaseLine.WHAT) < 1) {
                throw new ApiException(PurchaseStructs.Error.INVALID_ITEM);
            }
            productIds.add(line.productId());
        }
        // every product the lines name exists: one count of them
        if (this.products.count(new ProductCriteria()
                .withProductId(productId -> productId.in(List.copyOf(productIds)))) != productIds.size()) {
            throw new ApiException(PurchaseStructs.Error.PRODUCT_NOT_FOUND);
        }

        // No date and no prices: a purchase is dated when it is recorded, and each item costs what its product costs
        // then — both decided by the repository, not by the request.
        var purchase = new Purchase()
                .withUser(new User()
                        .withId(this.userId))
                .withItems(new ArrayList<>());
        for (var line : lines) {
            purchase.items()
                    .add(new PurchaseItem()
                            .withProduct(new Product()
                                    .withId(line.productId()))
                            .withAmount(line.quantity()));
        }
        // a copy of this checkout recorded meanwhile, by another transaction, is the purchase answered
        return this.purchases.insertForCheckout(purchase, checkoutId);
    }

}
