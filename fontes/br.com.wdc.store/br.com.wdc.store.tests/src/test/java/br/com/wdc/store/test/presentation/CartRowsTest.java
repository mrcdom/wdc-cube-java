package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.store.api.product.ProductPricesQuery;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.api.purchase.ReceiptQuery;
import br.com.wdc.store.domain.StoreTransactions;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.product.ProductCriteria;
import br.com.wdc.store.domain.product.ProductRepository;
import br.com.wdc.store.domain.purchase.Purchase;
import br.com.wdc.store.domain.purchase.PurchaseCriteria;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemCriteria;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemRepository;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.StorageKeys;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartManager;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.StoreApplicationMock;
import br.com.wdc.store.test.mock.viewimpl.CartViewMock;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.mock.viewimpl.ReceiptViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/** The cart's rows: one per product, each with its own actions, following the cart as it changes. */
public class CartRowsTest extends BasePresentationTest {

    private static HomeViewMock home(StoreApplicationMock app) {
        return HomeViewMock.cast(app.viewOf(app.getRootView().scope.content.get()));
    }

    private HomeViewMock home() {
        return home(this.app);
    }

    private CartScope cart() {
        return CartViewMock.cast(this.app.viewOf(home().scope.content.get())).scope;
    }

    private static void signInAsAdmin(StoreApplicationMock app) {
        new LoginKeys(app).flip();
        var login = LoginViewMock.cast(app.viewOf(app.getRootView().scope.content.get()));
        login.scope.userName.set("admin");
        login.scope.onEnter.run("admin", "admin");
        home(app);
    }

    private void signInAsAdmin() {
        signInAsAdmin(this.app);
    }

    /** Adds the product to the cart, which leaves the user in the cart. */
    private void add(long productId, int quantity) {
        home().getProductsPanelScope().onOpenProduct.run(productId);
        ProductViewMock.cast(this.app.viewOf(home().scope.content.get())).scope.onAddToCart.run(quantity);
    }

    private static Product product(long productId) {
        return ProductRepository.BEAN.get()
                .fetchById(productId, null);
    }

    private static double priceOf(long productId) {
        return product(productId).price();
    }

    /** The store changes what a product costs, while it sits in a cart. */
    private static void reprice(long productId, double price) {
        assertTrue(StoreTransactions.BEAN.get()
                .requiredCall(tx -> ProductRepository.BEAN.get()
                        .update(new Product()
                                .withId(productId)
                                .withPrice(price))));
    }

    private static int purchasesOfAdmin() {
        return PurchaseRepository.BEAN.get()
                .count(new PurchaseCriteria()
                        .withUserId(DBReset.ADMIN_ID));
    }

    private static Set<Long> purchaseIdsOfAdmin() {
        var ids = new HashSet<Long>();
        for (Purchase purchase : PurchaseRepository.BEAN.get()
                .fetch(new PurchaseCriteria()
                        .withUserId(DBReset.ADMIN_ID))) {
            ids.add(purchase.id());
        }
        return ids;
    }

    private static List<Long> idsOf(CartScope cart) {
        return cart.rows.get()
                .stream()
                .map(row -> row.id.get())
                .toList();
    }

    /** A row shows its product's name, price, quantity and image; the cart its total; the badge counts units. */
    @Test
    public void aRow_showsItsProduct_andTheCartItsTotal() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        add(DBReset.FLASH_DRIVE_2GB_ID, 1);

        var cart = cart();
        assertEquals(List.of(DBReset.WILSON_BALL_ID, DBReset.FLASH_DRIVE_2GB_ID), idsOf(cart));
        var ball = cart.rows.get()
                .get(0);
        assertEquals(product(DBReset.WILSON_BALL_ID).name(), ball.name.get());
        assertEquals(priceOf(DBReset.WILSON_BALL_ID), ball.price.get(), 1e-9);
        assertEquals(Integer.valueOf(2), ball.quantity.get());
        assertEquals("image/product/" + DBReset.WILSON_BALL_ID + ".png", ball.image.get());

        var expected = 2 * priceOf(DBReset.WILSON_BALL_ID) + priceOf(DBReset.FLASH_DRIVE_2GB_ID);
        assertEquals(expected, cart.total.get(), 1e-9);
        assertEquals("units, not rows", Integer.valueOf(3), home().scope.cartItemCount.get());
    }

    /** Removing one of two rows asks naming the product, then keeps the same other row and the user in the cart. */
    @Test
    public void removingOneOfTwoRows_keepsTheOtherOne_andTheUserInTheCart() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        add(DBReset.FLASH_DRIVE_2GB_ID, 1);
        var cart = cart();
        var ball = cart.rows.get()
                .get(0);
        var flashDrive = cart.rows.get()
                .get(1);

        ball.onRemove.run();
        var question = (ConfirmScope<?>) this.app.getDialogs()
                .current();
        assertEquals(Messages.cartRemoveQuestion("Wilson Ball"), question.message.get());
        assertEquals("nothing is removed before the user confirms", 2, cart.rows.get()
                .size());
        this.app.answer(true);

        assertSame("still in the cart", cart, cart());
        assertEquals(1, cart.rows.get()
                .size());
        assertSame("the row that stays is the same one", flashDrive, cart.rows.get()
                .get(0));
        assertEquals(priceOf(DBReset.FLASH_DRIVE_2GB_ID), cart.total.get(), 1e-9);
        assertEquals(Integer.valueOf(1), home().scope.cartItemCount.get());
        assertNull(cart.error.get());
    }

    /** Removing the last row takes the user back to the Home, with the cart and its badge empty. */
    @Test
    public void removingTheLastRow_takesTheUserBackToTheHome() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 1);

        cart().rows.get()
                .get(0).onRemove.run();
        this.app.answer(true);

        assertNull("an empty cart is not shown", home().scope.content.get());
        assertEquals(Integer.valueOf(0), home().scope.cartItemCount.get());
        assertEquals(0, this.app.getCart()
                .getSize());
    }

    /** One is the least quantity a row takes; zero is refused and the row keeps what it had. */
    @Test
    public void aQuantityOfOne_isTheLeastARowAccepts() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 3);
        var cart = cart();
        var row = cart.rows.get()
                .get(0);

        row.onModifyQuantity.run(1);

        assertNull(cart.error.get());
        assertEquals(Integer.valueOf(1), row.quantity.get());
        assertEquals(priceOf(DBReset.WILSON_BALL_ID), cart.total.get(), 1e-9);
        assertEquals(Integer.valueOf(1), home().scope.cartItemCount.get());

        row.onModifyQuantity.run(0);

        assertEquals(1, cart.error.code());
        assertEquals(Messages.errorCartQuantityBelowOne(), cart.error.message());
        assertEquals("refused: the row keeps what it had", Integer.valueOf(1), row.quantity.get());
        assertEquals(Integer.valueOf(1), home().scope.cartItemCount.get());
    }

    /** A quantity that did not come is refused, and so is the quantity of a row whose product already left. */
    @Test
    public void aQuantityThatDidNotCome_isRefused_andSoIsTheOneOfARowAlreadyRemoved() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        add(DBReset.FLASH_DRIVE_2GB_ID, 1);
        var cart = cart();
        var ball = cart.rows.get()
                .get(0);
        var flashDrive = cart.rows.get()
                .get(1);

        flashDrive.onModifyQuantity.run(null);

        assertEquals(6, cart.error.code());
        assertEquals(Messages.errorCartQuantityMalformed(), cart.error.message());
        assertEquals(Integer.valueOf(1), flashDrive.quantity.get());

        // a view still showing a row whose product has left the cart
        ball.onRemove.run();
        this.app.answer(true);
        ball.onModifyQuantity.run(5);

        assertEquals(2, cart.error.code());
        assertEquals(Messages.errorCartProductNotFound(), cart.error.message());
        assertSame(flashDrive, cart.rows.get()
                .get(0));
        assertEquals(1, cart.rows.get()
                .size());
        assertEquals(Integer.valueOf(1), home().scope.cartItemCount.get());
        assertSame("still in the cart", cart, cart());
    }

    /** Buying an empty cart records no purchase and keeps the user in the cart, told why. */
    @Test
    public void buyingAnEmptyCart_recordsNoPurchase() {
        signInAsAdmin();
        var before = PurchaseRepository.BEAN.get()
                .count(new PurchaseCriteria());
        new CartKeys(this.app).flip();
        var cart = cart();

        cart.onBuy.run();

        assertEquals(3, cart.error.code());
        assertEquals(Messages.errorCartEmptyPurchase(), cart.error.message());
        assertEquals(before, PurchaseRepository.BEAN.get()
                .count(new PurchaseCriteria()));
        assertSame("the user stays in the cart, told why", cart, cart());
    }

    /** Buying records one purchase of the user with what was in the cart, and its receipt shows that total. */
    @Test
    public void buying_recordsWhatWasInTheCart_emptiesIt_andShowsItsReceipt() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        add(DBReset.FLASH_DRIVE_2GB_ID, 1);
        var total = cart().total.get();
        var purchasesBefore = purchaseIdsOfAdmin();

        cart().onBuy.run();

        var receipt = ReceiptViewMock.cast(this.app.viewOf(home().scope.content.get())).scope;
        assertTrue("it comes right after the purchase", receipt.notifySuccess.get());
        assertEquals(total, receipt.receipt.get().total, 1e-9);
        assertEquals(List.of(2, 1), receipt.receipt.get().items.stream()
                .map(item -> item.quantity)
                .toList());

        var made = purchaseIdsOfAdmin();
        made.removeAll(purchasesBefore);
        assertEquals("one purchase, of the user signed in", 1, made.size());
        var items = PurchaseItemRepository.BEAN.get()
                .fetch(new PurchaseItemCriteria()
                        .withPurchaseId(made.iterator()
                                .next()));
        assertEquals(Map.of(DBReset.WILSON_BALL_ID, 2, DBReset.FLASH_DRIVE_2GB_ID, 1), Map.of(
                items.get(0).productId(), items.get(0).amount(),
                items.get(1).productId(), items.get(1).amount()));
        assertEquals(2, items.size());
    }

    /** Prices that changed but still add up to the total on screen are bought with no notice. */
    @Test
    public void pricesThatChangedButAddUpToTheTotalShown_areBoughtWithNoNotice() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 1);
        add(DBReset.FLASH_DRIVE_2GB_ID, 1);
        var cart = cart();
        var shown = cart.total.get();
        var before = purchasesOfAdmin();
        reprice(DBReset.WILSON_BALL_ID, cart.rows.get()
                .get(0).price.get() + 1.0);
        reprice(DBReset.FLASH_DRIVE_2GB_ID, cart.rows.get()
                .get(1).price.get() - 1.0);

        cart.onBuy.run();

        assertNull("the user is told only when the total on screen is not what will be charged", cart.error.get());
        assertNull("no warning", this.app.getDialogs()
                .current());
        assertEquals(before + 1, purchasesOfAdmin());
        assertEquals(shown, ReceiptViewMock.cast(this.app.viewOf(home().scope.content.get())).scope.receipt.get().total,
                1e-9);
    }

    /**
     * A product that no longer exists leaves the cart instead of being bought, and so the cart kept for a reload; the
     * rest is bought on the next try.
     */
    @Test
    public void aProductThatNoLongerExists_leavesTheCartInsteadOfBeingBought_andTheRestIsBoughtOnTheNextTry() {
        var shortLived = new Product()
                .withName("Short-lived")
                .withPrice(12.5)
                .withDescription("Withdrawn while in a cart");
        assertTrue(ProductRepository.BEAN.get()
                .insert(shortLived));
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        add(shortLived.id(), 3);
        var cart = cart();
        var ball = cart.rows.get()
                .get(0);
        var before = purchasesOfAdmin();
        assertEquals(1, (int) StoreTransactions.BEAN.get()
                .requiredCall(tx -> ProductRepository.BEAN.get()
                        .delete(new ProductCriteria()
                                .withProductId(shortLived.id()))));

        cart.onBuy.run();

        assertEquals(before, purchasesOfAdmin());
        assertSame("still in the cart", cart, cart());
        assertEquals(2, cart.error.code());
        assertEquals(Messages.errorCartProductNotFound(), cart.error.message());
        assertEquals("what cannot be bought is no longer there", List.of(ball), cart.rows.get());
        assertEquals(2 * priceOf(DBReset.WILSON_BALL_ID), cart.total.get(), 1e-9);
        assertEquals(Integer.valueOf(2), home().scope.cartItemCount.get());
        assertEquals("nor in the cart kept for a reload",
                new CartManager.Snapshot(DBReset.ADMIN_ID, Map.of(DBReset.WILSON_BALL_ID, 2)),
                CartManager.Snapshot.parse(this.app.clientSessionStore()
                        .get(StorageKeys.CART)));

        cart.onBuy.run();

        assertEquals(before + 1, purchasesOfAdmin());
        assertEquals(List.of(2), ReceiptViewMock.cast(this.app.viewOf(home().scope.content.get())).scope.receipt.get().items
                .stream()
                .map(item -> item.quantity)
                .toList());
    }

    /** When the prices cannot be read again, nothing is bought and the cart stays as it was, told why. */
    @Test
    public void whenThePricesCannotBeReadAgain_nothingIsBought_andTheCartStaysAsItWas() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        var cart = cart();
        var shown = cart.total.get();
        var before = purchasesOfAdmin();
        this.intercepts.around(ProductPricesQuery.class, (action, next) -> {
            throw new ApiException(Api.Error.UNAVAILABLE);
        });

        cart.onBuy.run();

        assertEquals(before, purchasesOfAdmin());
        assertEquals(4, cart.error.code());
        assertEquals(Messages.errorDatabaseOffline(), cart.error.message());
        assertEquals(shown, cart.total.get(), 1e-9);
        assertEquals(Integer.valueOf(2), cart.rows.get()
                .get(0).quantity.get());
    }

    /** A purchase recorded is made, even when the Home cannot load its purchases panel again after it. */
    @Test
    public void aPurchaseRecorded_isMade_evenWhenTheHomeCannotReloadItsPanelsAfterIt() {
        signInAsAdmin();
        // the panel knows how many purchases it fits: the home reloads it after every purchase
        home().getPurchasesPanelScope().onItemSizeCapacityChanged.run(5);
        add(DBReset.WILSON_BALL_ID, 2);
        var before = purchasesOfAdmin();
        var cart = cart();
        var gone = new AtomicBoolean();
        this.intercepts.around(PurchaseCreate.class, (action, next) -> {
            var outcome = next.run(action);
            gone.set(true);
            return outcome;
        });
        this.intercepts.around(PurchasesPageQuery.class, (action, next) -> {
            if (gone.get()) {
                throw new ApiException(Api.Error.UNAVAILABLE);
            }
            return next.run(action);
        });

        cart.onBuy.run();

        assertEquals(before + 1, purchasesOfAdmin());
        assertNull("nothing tells the user to try again: that would buy it all twice", cart.error.get());
        assertTrue(ReceiptViewMock.cast(this.app.viewOf(home().scope.content.get())).scope.notifySuccess.get());
        assertEquals(0, this.app.getCart()
                .getSize());
        assertEquals(Integer.valueOf(0), home().scope.cartItemCount.get());
    }

    /**
     * When the receipt of a purchase just made cannot be shown, the user stays in the cart, now empty, told of the
     * failure as an unexpected one and never to try again.
     */
    @Test
    public void whenTheReceiptOfAPurchaseJustMadeCannotBeShown_theCartOnScreenIsEmpty_andNothingSaysTryAgain() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        var before = purchasesOfAdmin();
        var cart = cart();
        this.intercepts.around(ReceiptQuery.class, (action, next) -> {
            throw new ApiException(Api.Error.UNAVAILABLE);
        });

        cart.onBuy.run();

        assertEquals(before + 1, purchasesOfAdmin());
        assertSame("the receipt could not be shown: still in the cart", cart, cart());
        assertTrue("what was bought is no longer there to buy again", cart.rows.get()
                .isEmpty());
        assertEquals(0.0, cart.total.get(), 1e-9);
        assertNotEquals("the purchase did not fail", 4, cart.error.code());
        assertNotNull("the failure to show the receipt is told as what it is", this.app.getRootView().scope.errorMessage
                .get());
    }

    /** Exactly the most a cart takes is kept, added or set, and nothing is said. */
    @Test
    public void exactlyTheMostACartTakes_isKept_andNothingIsSaid() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, CartManager.MAX_QUANTITY);

        var row = cart().rows.get()
                .get(0);
        assertEquals(Integer.valueOf(CartManager.MAX_QUANTITY), row.quantity.get());
        assertNull("the most is still within what a cart takes", cart().error.get());

        row.onModifyQuantity.run(5);
        row.onModifyQuantity.run(CartManager.MAX_QUANTITY);

        assertEquals(Integer.valueOf(CartManager.MAX_QUANTITY), row.quantity.get());
        assertNull(cart().error.get());
    }

    /** A row asked for more than the most stays at the most, and the notice carries which that is. */
    @Test
    public void aRowAskedForMoreThanTheMost_staysAtTheMost_andTheUserIsToldWhichItIs() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, 2);
        var row = cart().rows.get()
                .get(0);

        row.onModifyQuantity.run(CartManager.MAX_QUANTITY + 1);

        assertEquals(Integer.valueOf(CartManager.MAX_QUANTITY), row.quantity.get());
        assertEquals(CartManager.MAX_QUANTITY * priceOf(DBReset.WILSON_BALL_ID), cart().total.get(), 1e-6);
        assertEquals(Integer.valueOf(CartManager.MAX_QUANTITY), home().scope.cartItemCount.get());
        assertEquals(8, cart().error.code());
        assertEquals(Messages.errorCartQuantityAboveMaximum(CartManager.MAX_QUANTITY), cart().error.message());
        assertNotNull("the notice carries the maximum: the views do not know it", cart().error.message()
                .args()
                .get("max"));
    }

    /** The notice of a limited addition comes with that addition, not with the next one. */
    @Test
    public void theNoticeOfALimitedAddition_comesWithThatAddition_notWithTheNextOne() {
        signInAsAdmin();
        add(DBReset.WILSON_BALL_ID, CartManager.MAX_QUANTITY + 1);
        assertEquals(8, cart().error.code());

        add(DBReset.FLASH_DRIVE_2GB_ID, 1);

        assertEquals(2, cart().rows.get()
                .size());
        assertNull("this addition was kept whole", cart().error.get());
    }

    /** A kept cart with more than the most comes back at the most, and nobody is told of what they did not ask. */
    @Test
    public void aSavedCartWithMoreThanTheMost_comesBackAtTheMost_andNobodyIsToldOfWhatTheyDidNotAsk() {
        // what the session kept was written by an older version, or by hand: no screen asks for this much
        var reloaded = new StoreApplicationMock();
        reloaded.clientSessionStore()
                .set(StorageKeys.CART, DBReset.ADMIN_ID + "|" + DBReset.WILSON_BALL_ID + ":"
                        + (CartManager.MAX_QUANTITY + 1) + "," + DBReset.FLASH_DRIVE_2GB_ID + ":3");
        try {
            signInAsAdmin(reloaded);
            new CartKeys(reloaded).flip();

            var home = home(reloaded);
            var cart = CartViewMock.cast(reloaded.viewOf(home.scope.content.get())).scope;
            assertEquals(List.of(DBReset.WILSON_BALL_ID, DBReset.FLASH_DRIVE_2GB_ID), idsOf(cart));
            assertEquals(List.of(CartManager.MAX_QUANTITY, 3), cart.rows.get()
                    .stream()
                    .map(row -> row.quantity.get())
                    .toList());
            assertEquals(Integer.valueOf(CartManager.MAX_QUANTITY + 3), home.scope.cartItemCount.get());
            assertNull(cart.error.get());
        } finally {
            reloaded.release();
        }
    }
}
