package br.com.wdc.store.presentation.presenter.restricted.cart;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.ScopeSlot;
import br.com.wdc.store.api.product.ProductPricesQuery;
import br.com.wdc.store.api.purchase.PurchaseStructs;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptKeys;

public class CartPresenter extends AbstractCubePresenter<StoreApplication, CartScope> {

    // :: Private Class Fields

    private static final Log LOG = Log.getLogger(CartPresenter.class);

    // :: Public Instance Fields

    // :: Internal Instance Fields

    private CartManager cart;
    private ScopeSlot ownerSlot;
    private Registration pendingErrorClear;

    /** The rows by product id: a row is reused while its item stays in the cart. */
    private final Map<Long, CartScope.CartItemScope> rowsById = new LinkedHashMap<>();

    // :: Constructor

    public CartPresenter(StoreApplication app) {
        super(app, new CartScope());
        this.cart = app.getCart();
        this.scope.onBuy.bind(this::onBuy);
        this.scope.onOpenProducts.bind(this::onOpenProducts);
    }

    // :: Events

    private void onBuy() {
        if (this.cart.getSize() == 0) {
            this.alertPurchaseOfEmptyCart();
            LOG.warn("onBuy: {}", this.scope.error.message());
            return;
        }

        // The total the user confirmed is the one bought: the prices are read again, and a change is shown, not bought
        var shown = cents(this.scope.total.get());
        var prices = new HashMap<Long, Double>();
        try {
            var read = this.app.actions()
                    .run(new ProductPricesQuery()
                            .withProductId(this.cart.getCartItems()
                                    .stream()
                                    .map(item -> item.id)
                                    .toList()))
                    .prices();
            for (var price : read) {
                if (price.productId() != null && price.price() != null) {
                    prices.put(price.productId(), price.price());
                }
            }
        } catch (ApiException caught) {
            if (!caught.is(Api.Error.UNAVAILABLE)) {
                throw caught;
            }
            this.alertDatabaseOffline();
            LOG.error("onBuy.alertDatabaseOffline: {}", this.scope.error.message(), caught);
            return;
        }
        var gone = this.cart.reprice(prices);
        this.syncRows();
        if (!gone.isEmpty()) {
            this.alertProductNotFound();
            LOG.warn("onBuy.alertProductNotFound: {} (products {})", this.scope.error.message(), gone);
            return;
        }
        if (cents(this.scope.total.get()) != shown) {
            this.alertPricesChanged();
            LOG.info("onBuy.alertPricesChanged: the total went from {} to {} cents", shown,
                    cents(this.scope.total.get()));
            return;
        }

        Long purchaseId;
        try {
            purchaseId = this.cart.commit(this.app.actions());
        } catch (ApiException caught) {
            if (caught.is(PurchaseStructs.Error.INVALID_ITEM)) {
                this.alertThereIsItemWhichValueIsLessThanOne();
                LOG.error("onBuy.alertThereIsItemWhichValueIsLessThanOne: {}", this.scope.error.message(), caught);
                return;
            }
            if (caught.is(PurchaseStructs.Error.PRODUCT_NOT_FOUND)) {
                this.alertProductNotFound();
                LOG.warn("onBuy.alertProductNotFound: {}", this.scope.error.message());
                return;
            }
            if (caught.is(Api.Error.UNAVAILABLE)) {
                this.alertDatabaseOffline();
                LOG.error("onBuy.alertDatabaseOffline: {}", this.scope.error.message(), caught);
                return;
            }
            throw caught;
        }

        // The purchase is made. From here on nothing may tell the user to try again: the rows follow the cart, now
        // empty, even if the receipt cannot be shown (that failure is the application's unexpected-error alert)
        try {
            new ReceiptKeys(this.app)
                    .withPurchaseId(purchaseId)
                    .withPurchaseMade(true)
                    .flip();
        } finally {
            this.syncRows();
        }
    }

    private void onOpenProducts() {
        new HomeKeys(this.app).flip();
    }

    // :: Cube API

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        this.syncRows();

        // Read on every call: a reused presenter goes where its parent puts it now, not where it was first put
        var keys = new CartKeys(this.app, intent);
        this.ownerSlot = keys.parentSlot();
        // no slot to show in: the navigation is refused, and undone
        if (this.ownerSlot == null) {
            return false;
        }
        if (keys.quantityLimited()) {
            this.alertQuantityLimited();
            LOG.info("applyParameters.alertQuantityLimited: {}", this.scope.error.message());
        }

        this.ownerSlot.setScope(this.scope);

        return true;
    }

    /** The timer of the message goes with the cart: it would clear the message of a cart no longer shown. */
    @Override
    public void release() {
        if (this.pendingErrorClear != null) {
            this.pendingErrorClear.remove();
            this.pendingErrorClear = null;
        }
    }

    // :: Rows

    private void modifyQuantity(long productId, Integer quantity) {
        if (quantity == null) {
            this.errorMalformedQuantityValue();
            LOG.warn("modifyQuantity.errorMalformedQuantityValue: {}", this.scope.error.message());
            return;
        }

        if (quantity < 1) {
            this.alertThereIsItemWhichValueIsLessThanOne();
            LOG.warn("modifyQuantity.alertThereIsItemWhichValueIsLessThanOne: {}", this.scope.error.message());
            return;
        }

        var kept = this.cart.modifyProductQuantity(productId, quantity);
        if (kept == null) {
            this.alertProductNotFound();
            LOG.warn("modifyQuantity.alertProductNotFound: {}", this.scope.error.message());
            return;
        }
        if (kept.limited()) {
            this.alertQuantityLimited();
            LOG.info("modifyQuantity.alertQuantityLimited: {}", this.scope.error.message());
        } else {
            this.scope.error.clear();
            this.cancelErrorClear();
        }
        this.syncRows();
    }

    private void removeProduct(long productId) {
        var modified = this.cart.removeProduct(productId);
        if (modified) {
            // the rows first: if the home fails to open, the cart comes back as it now is (the journal undoes props, not
            // the cart)
            this.syncRows();
            if (this.cart.getSize() == 0) {
                new HomeKeys(this.app).flip();
            }
        }
    }

    /**
     * Brings the rows in line with the cart: a new item gets a row (the view layer draws it), a row whose item stays
     * is reused and only its changed props redraw it, a row whose item left is dropped from the list.
     */
    private void syncRows() {
        var items = this.cart.getCartItems();
        var next = new ArrayList<CartScope.CartItemScope>(items.size());
        var present = new HashSet<Long>();
        var total = 0.0;

        for (var item : items) {
            var row = this.rowsById.get(item.id);
            if (row == null) {
                row = this.newRow(item.id);
                this.rowsById.put(item.id, row);
            }
            row.name.set(item.name);
            row.image.set(item.image);
            row.price.set(item.price);
            row.quantity.set(item.quantity);

            present.add(item.id);
            next.add(row);
            total += item.price * item.quantity;
        }

        this.rowsById.keySet().retainAll(present);

        this.scope.rows.set(next);
        this.scope.total.set(total);
    }

    private CartScope.CartItemScope newRow(long productId) {
        var row = new CartScope.CartItemScope();
        row.id.set(productId);
        var events = new RowEvents(productId);
        row.onRemove.bind(events::onRemove);
        row.onModifyQuantity.bind(events::onModifyQuantity);
        return row;
    }

    /** The events of one cart row: each one acts on the row's product. */
    private final class RowEvents {

        private final long productId;

        RowEvents(long productId) {
            this.productId = productId;
        }

        /** Asks first, naming the product. */
        void onRemove() {
            // a row a view still shows after its product left the cart: nothing to ask, nothing to remove
            var item = cart.getCartItems()
                    .stream()
                    .filter(candidate -> candidate.id == productId)
                    .findFirst()
                    .orElse(null);
            if (item == null) {
                return;
            }
            app.getDialogs()
                    .confirm(CartPresenter.this, Messages.cartRemoveQuestion(item.name), this::removeAnswered);
        }

        /** The item goes for a yes; one already gone is not removed twice. */
        void removeAnswered(boolean yes) {
            if (yes) {
                removeProduct(productId);
            }
        }

        void onModifyQuantity(Integer quantity) {
            modifyQuantity(productId, quantity);
        }
    }

    /** {@code amount} as the views show it: with two decimal places. */
    private static long cents(Double amount) {
        return amount == null ? 0L : Math.round(amount * 100);
    }

    // :: Message Methods

    /**
     * Clears the message in a while. The timer is swapped once the navigation that asked for it (the cart opened with
     * the quantity limited) is accepted: a navigation that fails gives the earlier message back, and its timer with it.
     */
    private void clearErrorAfterDelay() {
        this.app.afterCommit(() -> {
            if (this.isReleased()) {
                return;
            }
            if (this.pendingErrorClear != null) {
                this.pendingErrorClear.remove();
            }
            // the timer fires off the turn of the actions: the clear takes a turn, as an action does
            this.pendingErrorClear = ScheduledExecutor.BEAN.get().schedule(() -> this.app.runAction(() -> {
                this.scope.error.clear();
            }), Duration.ofSeconds(3));
        });
    }

    /**
     * Takes back the clear an earlier message asked for: a message given after this must not go in that message's
     * time. Once the navigation is accepted, as the timer was set.
     */
    private void cancelErrorClear() {
        this.app.afterCommit(() -> {
            if (this.pendingErrorClear != null) {
                this.pendingErrorClear.remove();
                this.pendingErrorClear = null;
            }
        });
    }

    protected void alertThereIsItemWhichValueIsLessThanOne() {
        this.scope.error.set(1, Messages.errorCartQuantityBelowOne());
        this.clearErrorAfterDelay();
    }

    protected void alertProductNotFound() {
        this.scope.error.set(2, Messages.errorCartProductNotFound());
        this.clearErrorAfterDelay();
    }

    protected void alertPurchaseOfEmptyCart() {
        this.scope.error.set(3, Messages.errorCartEmptyPurchase());
        this.clearErrorAfterDelay();
    }

    protected void alertDatabaseOffline() {
        this.scope.error.set(4, Messages.errorDatabaseOffline());
        this.clearErrorAfterDelay();
    }

    /** A warning the user closes: the new total is on screen, to look at before buying again. */
    protected void alertPricesChanged() {
        this.scope.error.clear();
        this.app.getDialogs()
                .alert(this, AlertSeverity.WARNING, Messages.errorCartPricesChanged());
    }

    /** Not a refusal: the quantity was kept at the most a cart takes, and the user is told which that is. */
    protected void alertQuantityLimited() {
        this.scope.error.set(8, Messages.errorCartQuantityAboveMaximum(CartManager.MAX_QUANTITY));
        this.clearErrorAfterDelay();
    }

    protected void errorMalformedQuantityValue() {
        this.scope.error.set(6, Messages.errorCartQuantityMalformed());
        this.clearErrorAfterDelay();
    }

}
