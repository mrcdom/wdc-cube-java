package br.com.wdc.store.presentation.presenter.restricted.cart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.purchase.PurchaseCreate.PurchaseLine;
import br.com.wdc.store.presentation.presenter.restricted.cart.structs.CartItem;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;

public class CartManager {

    private static final Log LOG = Log.getLogger(CartManager.class);

    /** The most units of one product a cart holds. */
    public static final int MAX_QUANTITY = 9_999;

    /**
     * What a cart item holds after a quantity was asked for it. {@code limited} says that more than
     * {@link #MAX_QUANTITY} was asked and the item stayed at it: the cart knows its bound, so whoever asked reads this
     * instead of comparing again, and tells the user.
     */
    public record Kept(int quantity, boolean limited) {

        /** {@code quantity} within what a cart item may hold, however far out it was asked (the sum is made wide). */
        static Kept of(long quantity) {
            return new Kept((int) Math.max(1L, Math.min(quantity, MAX_QUANTITY)), quantity > MAX_QUANTITY);
        }
    }

    /**
     * What a cart keeps between page reloads: whose it is and how many of each product, in the cart's order. Written as
     * {@code userId|productId:quantity,productId:quantity}; names and prices are read again from the products.
     */
    public record Snapshot(long userId, Map<Long, Integer> quantities) {

        public String format() {
            var sb = new StringBuilder().append(this.userId).append('|');
            var first = true;
            for (var entry : this.quantities.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                sb.append(entry.getKey()).append(':').append(entry.getValue());
                first = false;
            }
            return sb.toString();
        }

        /** @return the snapshot written by {@link #format()}, or {@code null} if the text is not one */
        public static Snapshot parse(String text) {
            if (text == null || text.isBlank()) {
                return null;
            }
            try {
                var bar = text.indexOf('|');
                var userId = Long.parseLong(text.substring(0, bar));
                var quantities = new LinkedHashMap<Long, Integer>();
                var items = text.substring(bar + 1);
                if (!items.isEmpty()) {
                    // every item, an empty one too: a trailing comma is no snapshot
                    for (var item : items.split(",", -1)) {
                        var colon = item.indexOf(':');
                        quantities.put(Long.parseLong(item.substring(0, colon)), Integer.parseInt(item.substring(colon + 1)));
                    }
                }
                return new Snapshot(userId, quantities);
            } catch (RuntimeException caught) {
                return null;
            }
        }
    }

    private final List<CartItem> cart = new ArrayList<>();

    /**
     * The id of the checkout of this cart, made at its first attempt to buy and kept until the cart changes or the
     * purchase is made: an attempt whose answer was lost is sent again under the same id, and the server answers the
     * purchase it already made instead of making a second one. It lives with the cart in memory, not across a reload.
     */
    private String checkoutId;

    private int listenerIdGen;
    private final Map<Integer, ThrowingRunnable> commitListenerMap = new HashMap<>();
    private final Map<Integer, ThrowingRunnable> changeListenerMap = new HashMap<>();

    public ThrowingRunnable addCommitListener(ThrowingRunnable listener) {
        var listenerID = listenerIdGen++;
        this.commitListenerMap.put(listenerID, listener);
        return () -> this.commitListenerMap.remove(listenerID);
    }

    public ThrowingRunnable addChangeListener(ThrowingRunnable listener) {
        var listenerID = listenerIdGen++;
        this.changeListenerMap.put(listenerID, listener);
        return () -> this.changeListenerMap.remove(listenerID);
    }

    /** A copy of the cart's items: what the cart does after this does not change them. */
    public List<CartItem> getCartItems() {
        var items = new ArrayList<CartItem>(this.cart.size());
        for (var item : this.cart) {
            items.add(item.copy());
        }
        return Collections.unmodifiableList(items);
    }

    /**
     * Adds {@code quantity} units of the product. Answers what its item holds now: the sum, or the most a cart takes
     * when the sum passes it ({@link Kept#limited()}).
     */
    public Kept addProduct(ProductInfo product, int quantity) {
        Kept kept = null;
        for (var item : this.cart) {
            if (item.id == product.id) {
                kept = Kept.of((long) item.quantity + quantity);
                item.quantity = kept.quantity();
                break;
            }
        }

        if (kept == null) {
            kept = Kept.of(quantity);
            this.cart.add(CartItem.create(product, kept.quantity()));
        }

        this.changed();
        return kept;
    }

    /**
     * Sets how many units of the product the cart has. Answers what the item holds now ({@code quantity}, or the most a
     * cart takes when more was asked), or {@code null} when the product is not in the cart.
     */
    public Kept modifyProductQuantity(long productId, int quantity) {
        Kept kept = null;
        var modified = false;

        for (var cartItem : this.cart) {
            if (cartItem.id == productId) {
                kept = Kept.of(quantity);
                modified = cartItem.quantity != kept.quantity();
                cartItem.quantity = kept.quantity();
                break;
            }
        }

        // the same quantity again is the same cart: a checkout tried before is still the same purchase
        if (modified) {
            this.changed();
        }

        return kept;
    }

    /**
     * Brings the cart to what its products cost now ({@code prices}, by product id): each item takes its product's
     * current price, and an item whose product is not there (it no longer exists, and cannot be bought) leaves the
     * cart. Answers the ids of the products that left.
     */
    public List<Long> reprice(Map<Long, Double> prices) {
        var gone = new ArrayList<Long>();
        var it = this.cart.iterator();
        while (it.hasNext()) {
            var cartItem = it.next();
            var price = prices.get(cartItem.id);
            if (price == null) {
                gone.add(cartItem.id);
                it.remove();
            } else {
                cartItem.price = price;
            }
        }

        // the header counter and the cart kept for a reload hold quantities, not prices: they change only with an item
        if (!gone.isEmpty()) {
            this.changed();
        }
        return gone;
    }

    public boolean removeProduct(long productId) {
        var modified = false;

        var it = this.cart.iterator();
        while (it.hasNext()) {
            var cartItem = it.next();
            if (cartItem.id == productId) {
                it.remove();
                modified = true;
                break;
            }
        }

        if (modified) {
            this.changed();
        }

        return modified;
    }

    /**
     * Buys what the cart holds, as the session's user, empties it and tells the listeners; answers the purchase id. Each
     * item costs what its product costs when the purchase is recorded: the cart's price is what the screen showed, not
     * what is charged. Once the purchase is recorded it is made, whatever a listener does: a listener that fails (the
     * Home reloading its panels with the network gone) is logged, the others still run, and the caller still gets the
     * purchase; told of a failure, the user would buy it all again. A failed attempt keeps its checkout id: the next
     * one, of the same cart, is the same purchase, whether or not the server had made it.
     */
    public Long commit(ActionRunner actions) {
        var lines = new ArrayList<PurchaseLine>();
        for (var item : this.cart) {
            lines.add(new PurchaseLine(item.id, item.quantity));
        }
        if (this.checkoutId == null) {
            this.checkoutId = UUID.randomUUID().toString();
        }
        var purchaseId = actions.run(new PurchaseCreate()
                .withCheckoutId(this.checkoutId)
                .withLines(lines))
                .purchaseId();
        this.clear();

        for (var listener : new ArrayList<>(this.changeListenerMap.values())) {
            tell(listener, purchaseId);
        }

        for (var listener : new ArrayList<>(this.commitListenerMap.values())) {
            tell(listener, purchaseId);
        }
        return purchaseId;
    }


    /** The cart's {@link Snapshot}, for the given owner. */
    public Snapshot snapshot(long userId) {
        var quantities = new LinkedHashMap<Long, Integer>();
        for (var item : this.cart) {
            quantities.put(item.id, item.quantity);
        }
        return new Snapshot(userId, quantities);
    }

    public int getItemCount() {
        var count = 0;
        for (var item : this.cart) {
            count += item.quantity;
        }
        return count;
    }

    public int getSize() {
        return this.cart.size();
    }

    public void clear() {
        this.cart.clear();
        this.checkoutId = null;
    }

    /** Tells {@code listener} the purchase was made; a failure is logged, and the purchase stays made. */
    private static void tell(ThrowingRunnable listener, Long purchaseId) {
        try {
            listener.runThrows();
        } catch (Exception caught) {
            LOG.error("A cart listener failed after purchase " + purchaseId, caught);
        }
    }

    /** The cart changed: what {@link #commit} buys next is another purchase. */
    private void changed() {
        this.checkoutId = null;
        for (var listener : new ArrayList<>(this.changeListenerMap.values())) {
            listener.run();
        }
    }
}
