package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.framework.api.session.SessionQuery;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.BaseBusinessTest;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * An action only some roles may run, in the same process: a price is changed by an administrator, and refused to a
 * customer, who learns nothing about the product either.
 */
public class ProductPriceUpdateTest extends BaseBusinessTest {

    private static UserSession signIn(String userName) {
        var session = new UserSession(TestEnvironment::actions);
        session.signIn(userName, userName);
        return session;
    }

    private static Double priceOf(UserSession session, Long productId) {
        return session.actions().run(new ProductQuery()
                .withProductId(productId))
                .product()
                .price();
    }

    @Test
    public void anAdministrator_changesThePrice() {
        var admin = signIn("admin");

        var product = admin.actions().run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(12.34))
                .product();

        assertEquals(12.34, product.price(), 0.0);
        assertEquals("the new price is kept", 12.34, priceOf(admin, DBReset.FLASH_DRIVE_2GB_ID), 0.0);
    }

    @Test
    public void aCustomer_isForbidden_andThePriceStays() {
        var customer = signIn("jdoe");

        var refused = assertThrows(ApiException.class, () -> customer.actions().run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(0.01)));

        assertTrue(refused.code(), refused.is(Api.Error.FORBIDDEN));
        assertEquals(16.0, priceOf(customer, DBReset.FLASH_DRIVE_2GB_ID), 0.0);
    }

    @Test
    public void aCustomer_isForbidden_beforeTheProductIsLookedFor() {
        var refused = assertThrows(ApiException.class, () -> signIn("jdoe").actions().run(new ProductPriceUpdate()
                .withProductId(999_999L)
                .withPrice(1.0)));

        assertTrue("forbidden, not not found: " + refused.code(), refused.is(Api.Error.FORBIDDEN));
    }

    @Test
    public void anAdministrator_isRefusedAnInvalidPrice() {
        var admin = signIn("admin");

        for (var price : new Double[] { null, 0.0, -1.0, 1.001, 1_000_000.01 }) {
            var refused = assertThrows(ApiException.class, () -> admin.actions().run(new ProductPriceUpdate()
                    .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                    .withPrice(price)));
            assertTrue(price + ": " + refused.code(), refused.is(ProductStructs.Error.INVALID_PRICE));
        }
        // JSON has no such numbers: the request cannot carry them, in the process as over the network
        for (var price : new Double[] { Double.NaN, Double.POSITIVE_INFINITY }) {
            var refused = assertThrows(ApiException.class, () -> admin.actions().run(new ProductPriceUpdate()
                    .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                    .withPrice(price)));
            assertTrue(price + ": " + refused.code(), refused.is(Api.Error.INVALID_INPUT));
        }
        assertEquals(16.0, priceOf(admin, DBReset.FLASH_DRIVE_2GB_ID), 0.0);
    }

    @Test
    public void anAdministrator_changesTheHighestPrice() {
        var product = signIn("admin").actions().run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(ProductPriceUpdate.MAX_PRICE))
                .product();

        assertEquals(ProductPriceUpdate.MAX_PRICE, product.price(), 0.0);
    }

    @Test
    public void anAdministrator_findsNoProductThatDoesNotExist() {
        var refused = assertThrows(ApiException.class, () -> signIn("admin").actions().run(new ProductPriceUpdate()
                .withProductId(999_999L)
                .withPrice(1.0)));

        assertTrue(refused.code(), refused.is(ProductStructs.Error.NOT_FOUND));
    }

    @Test
    public void theSessionUser_carriesTheRoles() {
        assertEquals(List.of("ADMIN"), signIn("admin").actions().run(new SessionQuery())
                .user()
                .roles());
        assertEquals(List.of("CUSTOMER"), signIn("jdoe").actions().run(new SessionQuery())
                .user()
                .roles());
    }

}
