package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;
import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.store.i18n.Messages;

/**
 * The product screen offers a change of price only to a role that may make it, and a client that asks anyway is
 * refused by the server and stops being offered it.
 */
public class ProductPriceEditingTest extends BasePresentationTest {

    private ProductViewMock openProductAs(String userName) {
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();
        LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get())).scope.onEnter.run(userName, userName);

        var homeView = HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        homeView.getProductsPanelScope().onOpenProduct.run(DBReset.FLASH_DRIVE_2GB_ID);

        homeView = HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        return ProductViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
    }

    @Test
    public void anAdministrator_isOfferedTheChange_andMakesIt() {
        var productView = openProductAs("admin");
        assertTrue("offered to the administrator", productView.scope.priceEditable.get());

        productView.scope.onChangePrice.run("12.34");
        var question = (ConfirmScope<?>) this.app.getDialogs().current();
        assertEquals(Messages.productChangePriceQuestion("2GB Flash Drive", "$16.00", "$12.34"), question.message.get());
        assertEquals("not yet changed", 16.0, productView.scope.product.get().price, 0.0);

        this.app.answer(true);

        assertNull("no error: " + productView.scope.error.message(), productView.scope.error.get());
        assertEquals(12.34, productView.scope.product.get().price, 0.0);
        var done = (AlertScope<?>) this.app.getDialogs().current();
        assertEquals(AlertSeverity.SUCCESS, done.severity.get());
        assertEquals(Messages.productPriceChanged("2GB Flash Drive", "$12.34"), done.message.get());
        this.app.closeAlert();
        assertNull(this.app.getDialogs().current());
    }

    @Test
    public void aNo_leavesThePrice() {
        var productView = openProductAs("admin");

        productView.scope.onChangePrice.run("12.34");
        this.app.answer(false);

        assertNull(this.app.getDialogs().current());
        assertEquals(16.0, productView.scope.product.get().price, 0.0);
    }

    @Test
    public void aPriceThatIsNotANumber_isTold() {
        var productView = openProductAs("admin");

        productView.scope.onChangePrice.run("twelve");

        assertEquals(4, productView.scope.error.code());
        assertEquals("error.product.priceMalformed", productView.scope.error.message().key());
        assertEquals(16.0, productView.scope.product.get().price, 0.0);
    }

    @Test
    public void aPriceTheServerRefuses_isTold() {
        var productView = openProductAs("admin");

        productView.scope.onChangePrice.run("0");
        this.app.answer(true);

        assertEquals(5, productView.scope.error.code());
        assertEquals("apiError.product.invalidPrice", productView.scope.error.message().key());
        assertTrue("still offered", productView.scope.priceEditable.get());
    }

    @Test
    public void aCustomer_isNotOfferedTheChange() {
        var productView = openProductAs("jdoe");

        assertFalse(productView.scope.priceEditable.get());
    }

    @Test
    public void aCustomerWhoAsksAnyway_isForbidden_andStopsBeingOffered() {
        // A remote client sends whatever events it likes: the screen not offering it decides nothing
        var productView = openProductAs("jdoe");

        productView.scope.onChangePrice.run("0.01");
        this.app.answer(true);

        assertEquals(5, productView.scope.error.code());
        assertEquals("apiError.api.forbidden", productView.scope.error.message().key());
        assertFalse(productView.scope.priceEditable.get());
        assertEquals("the price stays", 16.0, productView.scope.product.get().price, 0.0);
    }

    @Test
    public void aPriceThatIsNotAFiniteNumber_isTold_andNotAsked() {
        var productView = openProductAs("admin");

        for (var typed : java.util.List.of("NaN", "Infinity", "-Infinity", "1e400")) {
            productView.scope.error.clear();
            productView.scope.onChangePrice.run(typed);

            assertEquals(typed, 4, productView.scope.error.code());
            assertNull(typed + ": nothing asked", this.app.getDialogs().current());
        }
    }

    @Test
    public void thePriceAsked_groupsTheThousands() {
        var productView = openProductAs("admin");

        productView.scope.onChangePrice.run("1234.5");

        var question = (ConfirmScope<?>) this.app.getDialogs().current();
        assertEquals(Messages.productChangePriceQuestion("2GB Flash Drive", "$16.00", "$1,234.50"),
                question.message.get());
    }

    /** Opens another product with the product screen already open: the same presenter, a new navigation. */
    private ProductViewMock openAnotherProduct() {
        new ProductKeys(this.app)
                .withProductId(DBReset.WILSON_BALL_ID)
                .flip();
        var homeView = HomeViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
        return ProductViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
    }

    @Test
    public void whatIsOffered_followsTheSession_atEachNavigation() {
        var productView = openProductAs("admin");
        assertTrue(productView.scope.priceEditable.get());

        this.app.getSubject().setRoles(java.util.List.of("CUSTOMER"));
        var another = openAnotherProduct();

        assertEquals("the same screen", productView.scope, another.scope);
        assertFalse("no longer offered", another.scope.priceEditable.get());
    }

    @Test
    public void aForbiddenChange_takesTheRoleFromTheSession() {
        // the session says a role the server no longer gives the user (roles changed without ending the session)
        var productView = openProductAs("jdoe");
        this.app.getSubject().setRoles(java.util.List.of("CUSTOMER", "MANAGER"));
        productView = openAnotherProduct();
        assertTrue("offered, as the session says", productView.scope.priceEditable.get());

        productView.scope.onChangePrice.run("0.01");
        this.app.answer(true);

        assertEquals("apiError.api.forbidden", productView.scope.error.message().key());
        assertEquals("the session no longer holds it", java.util.List.of("CUSTOMER"), this.app.getSubject().getRoles());
        new ProductKeys(this.app)
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .flip();
        assertFalse("nor is it offered on the next product", productView.scope.priceEditable.get());
    }

}
