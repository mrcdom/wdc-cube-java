package br.com.wdc.store.test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.junit.Test;

import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.presentation.presenter.RootKeys;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartKeys;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductKeys;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.CartViewMock;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.mock.viewimpl.ReceiptViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * A reused presenter of a place inside the Home puts its scope in the slot its parent offers now: the navigation
 * reuses a presenter by place, and the parent offers the slot again on every navigation, maybe another one.
 */
public class OwnerSlotTest extends BasePresentationTest {

    private HomeViewMock gotoRestricted() {
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();
        var loginView = LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        loginView.scope.userName.set("admin");
        loginView.scope.onEnter.run("admin", "admin");
        return HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
    }

    private HomeViewMock home() {
        return HomeViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
    }

    /** Applies the presenter at {@code place} again as a reused one, with a new owner slot: what it put there. */
    private Scope reapplyWithANewSlot(CubePlace place, Consumer<CubeIntent> configure) {
        var presenter = this.app.presenterAt(place);
        assertNotNull(place.toString(), presenter);
        var placed = new AtomicReference<Scope>();
        var intent = this.app.newIntent();
        configure.accept(intent);
        new RootKeys(this.app, intent).withParentSlot(placed::set);

        assertTrue("accepted", presenter.applyParameters(intent, false, true));
        return placed.get();
    }

    /** The product screen, reused, shows in the slot offered now. */
    @Test
    public void product_followsTheSlotOfferedNow() {
        var home = gotoRestricted();
        home.getProductsPanelScope().onOpenProduct.run(DBReset.FLASH_DRIVE_2GB_ID);
        var productView = ProductViewMock.cast(this.app.viewOf(home().scope.content.get()));

        var placed = reapplyWithANewSlot(ProductKeys.PLACE, intent -> new ProductKeys(this.app, intent)
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID));

        assertSame(productView.scope, placed);
    }

    /** The cart, reused, shows in the slot offered now. */
    @Test
    public void cart_followsTheSlotOfferedNow() {
        gotoRestricted();
        new CartKeys(this.app).flip();
        var cartView = CartViewMock.cast(this.app.viewOf(home().scope.content.get()));

        assertSame(cartView.scope, reapplyWithANewSlot(CartKeys.PLACE, intent -> {
        }));
    }

    /** The receipt, reused, shows in the slot offered now. */
    @Test
    public void receipt_followsTheSlotOfferedNow() {
        var home = gotoRestricted();
        home.getPurchasesPanelScope().onOpenReceipt.run(DBReset.ADMIN_SECOND_PURCHASE_ID);
        var receiptView = ReceiptViewMock.cast(this.app.viewOf(home().scope.content.get()));

        var placed = reapplyWithANewSlot(ReceiptKeys.PLACE, intent -> new ReceiptKeys(this.app, intent)
                .withPurchaseId(DBReset.ADMIN_SECOND_PURCHASE_ID));

        assertSame(receiptView.scope, placed);
    }
}
