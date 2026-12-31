package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.RestSession;
import br.com.wdc.store.test.util.TestEnvironment;

/** Over REST: a price is changed only by a role that may; a customer gets 403, no session gets 401. */
public class ProductPriceUpdateRestTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.REST);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    @Test
    public void anAdministrator_changesThePrice() {
        var admin = RestSession.signIn("admin");

        var product = admin.actions().run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(9.99))
                .product();

        assertEquals(9.99, product.price(), 0.0);
        assertEquals("the signed-in user's roles go with the session", List.of("ADMIN"),
                admin.signedIn().user().roles());
    }

    @Test
    public void aCustomer_isForbidden() {
        var customer = RestSession.signIn("jdoe");

        var refused = assertThrows(ApiException.class, () -> customer.actions().run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(0.01)));

        assertTrue(refused.code(), refused.is(Api.Error.FORBIDDEN));
        assertEquals(403, refused.error().status());
        assertEquals(16.0, customer.actions().run(new ProductQuery()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID))
                .product()
                .price(), 0.0);
    }

    @Test
    public void noSession_isAnExpiredOne() {
        var anonymous = TestEnvironment.actions(ApiSession.ANONYMOUS);
        var refused = assertThrows(ApiException.class, () -> anonymous.run(new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(1.0)));

        assertTrue(refused.code(), refused.is(Api.Error.SESSION_EXPIRED));
    }

}
