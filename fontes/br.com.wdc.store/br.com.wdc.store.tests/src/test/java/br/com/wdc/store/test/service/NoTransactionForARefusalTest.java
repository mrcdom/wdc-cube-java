package br.com.wdc.store.test.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.EnumSet;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.server.ImplementationChecks;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.framework.jooq.TransactionAwareConnectionProvider;
import br.com.wdc.framework.persistence.transaction.TransactionServiceImpl;
import br.com.wdc.store.api.product.ProductPriceUpdate;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.store.api.purchase.PurchaseCreate.PurchaseLine;
import br.com.wdc.store.domain.StoreTransactions;
import br.com.wdc.store.domain.security.Role;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.BaseBusinessTest;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A write refused for who asks is refused before its transaction (ADR 0158): an implementation's constructor checks
 * the roles and the user, and the invoker opens the transaction only once it is made. The Store's transactions count
 * the ones they begin, and its connections the statements; the framework's guard makes every implementation of the
 * Store as the invoker makes it (a public action's with no user; any other's with a user who holds no role and with
 * one who holds every role), and none touches the database.
 */
public class NoTransactionForARefusalTest extends BaseBusinessTest {

    private static long begun() {
        return ((TransactionServiceImpl) StoreTransactions.BEAN.get()).transactionsBegun();
    }

    @Test
    public void noImplementation_touchesTheDatabase_whenItIsMade() {
        var transactions = (TransactionServiceImpl) StoreTransactions.BEAN.get();
        var connections = (TransactionAwareConnectionProvider) StoreDSLContext.BEAN.get()
                .configuration()
                .connectionProvider();

        ImplementationChecks.assertMadeWithoutTheDatabase(StoreApiImpls.REGISTRY.get(),
                Role.names(EnumSet.allOf(Role.class)),
                () -> transactions.transactionsBegun() + connections.connectionsAcquired());
    }

    private static UserSession signIn(String userName) {
        var session = new UserSession(TestEnvironment::actions);
        session.signIn(userName, userName);
        return session;
    }

    private static ProductPriceUpdate priceChange() {
        return new ProductPriceUpdate()
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .withPrice(12.34);
    }

    @Test
    public void aWriteForSomeRoles_opensATransaction_forAUserWhoHoldsOne() {
        var admin = signIn("admin");
        var before = begun();

        admin.actions().run(priceChange());

        assertEquals("the price is written in one transaction", before + 1, begun());
    }

    @Test
    public void aWriteForSomeRoles_opensNone_forAUserWhoHoldsNone() {
        var customer = signIn("jdoe");
        var before = begun();

        var refused = assertThrows(ApiException.class, () -> customer.actions().run(priceChange()));

        assertTrue(refused.code(), refused.is(Api.Error.FORBIDDEN));
        assertEquals("no transaction for a refusal", before, begun());
    }

    @Test
    public void transactionsBegun_countsThePhysicalOnes_notTheJoined() {
        var tx = StoreTransactions.BEAN.get();
        var before = begun();

        tx.required(outer -> tx.required(inner -> tx.mandatory(joined -> {
        })));
        assertEquals("the nested ones join it", before + 1, begun());
        tx.required(outer -> tx.requiresNew(beside -> {
        }));
        assertEquals("a new one beside it is one more", before + 3, begun());
        tx.supports(none -> {
        });
        tx.notSupported(none -> {
        });
        tx.never(none -> {
        });
        assertEquals("without a transaction, none", before + 3, begun());
    }

    /**
     * A call with no user of an action that needs one is refused by the invoker, before it makes the implementation
     * (ADR 0163): what a constructor checks of the user is for a context the invoker never makes.
     */
    @Test
    public void aWriteForItsUser_opensNone_withNoUser() {
        var before = begun();

        var refused = assertThrows(ApiException.class, () -> TestEnvironment.actions(ApiSession.ANONYMOUS)
                .run(new PurchaseCreate()
                        .withCheckoutId("checkout-1")
                        .withLines(List.of(new PurchaseLine(DBReset.FLASH_DRIVE_2GB_ID, 1)))));

        assertTrue(refused.code(), refused.is(Api.Error.SESSION_EXPIRED));
        assertEquals("no transaction for a refusal", before, begun());
    }
}
