package br.com.wdc.store.test.service;

import static br.com.wdc.framework.domain.projection.ProjectionValues.PV;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.apache.commons.lang3.StringUtils;
import org.junit.Test;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.server.ApiCall;
import br.com.wdc.framework.api.server.ApiContext;
import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.store.api.product.ProductStructs.ProductItem;
import br.com.wdc.store.api.product.ProductListQuery;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.purchase.PurchaseStructs;
import br.com.wdc.store.api.purchase.PurchaseCreate.PurchaseLine;
import br.com.wdc.store.api.purchase.PurchasesPageQuery.PurchaseSummary;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.api.purchase.ReceiptQuery;
import br.com.wdc.framework.api.session.SessionStructs;
import br.com.wdc.store.domain.StoreTransactions;
import br.com.wdc.store.domain.product.Product;
import br.com.wdc.store.domain.purchase.Purchase;
import br.com.wdc.store.domain.purchase.PurchaseCriteria;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItem;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemCriteria;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemRepository;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.util.BaseBusinessTest;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * The store's actions, in the same process: what a presenter gets from each one, for the user of its session.
 */
@SuppressWarnings("java:S5961") // integration test — many assertions validate end-to-end flow
public class StoreActionTest extends BaseBusinessTest {

    private static UserSession signIn(String userName) {
        var session = new UserSession(TestEnvironment::actions);
        session.signIn(userName, userName);
        return session;
    }

    /**
     * The statement is ordered by purchase date, not by insertion order.
     *
     * <p>
     * The two only diverge when a purchase is entered with a date earlier than one already recorded — the case this
     * test builds. Ordered by key, the newly inserted purchase would head the list even though it happened two years
     * earlier.
     * </p>
     */
    @Test
    public void purchaseStatement_ordersByPurchaseDate_notByInsertionOrder() {
        // Last one inserted (highest id), yet the oldest of all.
        var backdated = new Purchase()
                .withUser(new User()
                        .withId(DBReset.ADMIN_ID))
                .withBuyDate(OffsetDateTime.of(2009, 5, 20, 10, 0, 0, 0, ZoneOffset.UTC))
                .withItems(new ArrayList<>());
        backdated.items()
                .add(new PurchaseItem()
                        .withProduct(new Product()
                                .withId(DBReset.FLASH_DRIVE_2GB_ID))
                        .withPrice(55.0)
                        .withAmount(1));
        PurchaseRepository.BEAN.get().insert(backdated);

        var statement = purchasesOf(signIn("admin"));

        assertEquals("the 2009 purchase has the highest id", backdated.id(),
                statement.stream().map(PurchaseSummary::id).max(Comparator.naturalOrder()).orElseThrow());
        assertNotEquals("the oldest one cannot head the statement", backdated.id(), statement.getFirst().id());
        assertEquals("the oldest one closes the list", backdated.id(), statement.getLast().id());
    }

    @Test
    public void aProjectionThroughTheRelations_readsTheUsersItems() {
        var usrPrj = new User()
                .withId(PV.i64)
                .withUserName(PV.str);

        var prdPrj = new Product()
                .withId(PV.i64)
                .withName(PV.str);

        var pchPrj = new Purchase()
                .withId(PV.i64)
                .withUser(usrPrj)
                .withBuyDate(PV.offsetDateTime);

        var itemPrj = new PurchaseItem()
                .withId(PV.i64)
                .withAmount(PV.i32)
                .withProduct(prdPrj)
                .withPrice(PV.f64)
                .withPurchase(pchPrj);

        var purchaseItemList = PurchaseItemRepository.BEAN.get()
                .fetch(new PurchaseItemCriteria()
                        .withUserId(DBReset.ADMIN_ID)
                        .withProjection(itemPrj));
        assertEquals("purchaseItemList.size()", 3, purchaseItemList.size());
    }

    @Test
    public void signIn_wrongPassword_isRejected() {
        var session = new UserSession(TestEnvironment::actions);
        var failure = assertThrows(ApiException.class, () -> session.signIn("admin", "wrong-password"));
        assertTrue(failure.is(SessionStructs.Error.INVALID_CREDENTIALS));
        assertFalse("a wrong password must not open the session", session.isOpen());
    }

    @Test
    public void signIn_unknownUser_isRejected() {
        var session = new UserSession(TestEnvironment::actions);
        var failure = assertThrows(ApiException.class, () -> session.signIn("nobody", "admin"));
        assertTrue(failure.is(SessionStructs.Error.INVALID_CREDENTIALS));
        assertFalse("a nonexistent user must not open the session", session.isOpen());
    }

    @Test
    public void aCustomerShopsAndReadsTheReceipt() {
        var session = new UserSession(TestEnvironment::actions);
        var signedIn = session.signIn("admin", "admin");
        assertEquals("the user must be the administrator", DBReset.ADMIN_ID, signedIn.user().id());
        assertEquals("the user's name did not match", "John Smith", signedIn.user().name());

        var products = session.actions().run(new ProductListQuery()).products();
        assertEquals(4, products.size());
        var names = products.stream().map(ProductItem::name).toList();
        assertEquals("the list is ordered by name", names.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList(),
                names);

        for (var product : products) {
            assertTrue("a product's name cannot be empty", StringUtils.isNotBlank(product.name()));
            assertTrue("a product's price is not negative", product.price() >= 0.0);

            var sameProduct = session.actions().run(new ProductQuery()
                    .withProductId(product.id()))
                    .product();
            assertEquals(product.id(), sameProduct.id());
            assertEquals(product.name(), sameProduct.name());
            assertEquals(product.price(), sameProduct.price(), 0.001);
            assertTrue("a product's description cannot be empty", StringUtils.isNotBlank(sameProduct.description()));
        }

        // Most recent first
        var purchases = purchasesOf(session);
        assertEquals(2, purchases.size());
        assertEquals(DBReset.ADMIN_SECOND_PURCHASE_ID, purchases.get(0).id());
        assertEquals(2, purchases.get(0).productNames().size());
        assertEquals(DBReset.ADMIN_FIRST_PURCHASE_ID, purchases.get(1).id());
        assertEquals(1, purchases.get(1).productNames().size());

        var purchaseId = session.actions().run(new PurchaseCreate()
                .withCheckoutId("checkout-1")
                .withLines(List.of(new PurchaseLine(DBReset.FLASH_DRIVE_2GB_ID, 1),
                            new PurchaseLine(DBReset.THREAD_SEAL_TAPE_ID, 2))))
                .purchaseId();
        assertEquals(Long.valueOf(DBReset.ADMIN_SECOND_PURCHASE_ID + 1), purchaseId);

        purchases = purchasesOf(session);
        assertEquals(3, purchases.size());
        var latestPurchase = purchases.getFirst();
        assertEquals(purchaseId, latestPurchase.id());
        assertEquals(2, latestPurchase.productNames().size());
        // The catalog's prices: one flash drive at 16.00 and two tapes at 2.67
        assertEquals(21.34, latestPurchase.total(), 0.001);

        var receipt = session.actions().run(new ReceiptQuery()
                .withPurchaseId(purchaseId))
                .receipt();
        assertNotNull(receipt);
        assertEquals(21.34, receipt.total(), 0.001);
        assertEquals(2, receipt.lines().size());
        assertEquals(16.0, receipt.lines().get(0).price(), 0.001);
        assertEquals(Integer.valueOf(1), receipt.lines().get(0).quantity());
        assertEquals("2GB Flash Drive", receipt.lines().get(0).productName());
        assertEquals(2.67, receipt.lines().get(1).price(), 0.001);
        assertEquals(Integer.valueOf(2), receipt.lines().get(1).quantity());
        assertEquals("Thread Seal Tape", receipt.lines().get(1).productName());

        var anotherUser = signIn("jroe");
        var notHers = assertThrows("another user's purchase is not found", ApiException.class,
                () -> anotherUser.actions().run(new ReceiptQuery()
                        .withPurchaseId(purchaseId))
                        .receipt());
        assertTrue(notHers.is(PurchaseStructs.Error.NOT_FOUND));
    }

    @Test
    public void aPurchaseOfAProductThatDoesNotExist_isRefused() {
        var session = signIn("admin");
        var before = PurchaseRepository.BEAN.get().count(new PurchaseCriteria());
        var failure = assertThrows(ApiException.class, () -> session.actions().run(new PurchaseCreate()
                .withCheckoutId("checkout-1")
                .withLines(List.of(new PurchaseLine(DBReset.FLASH_DRIVE_2GB_ID, 1), new PurchaseLine(-1L, 1))))
                .purchaseId());
        assertTrue(failure.is(PurchaseStructs.Error.PRODUCT_NOT_FOUND));
        assertEquals("nothing written", before, PurchaseRepository.BEAN.get().count(new PurchaseCriteria()));
    }

    // :: A purchase is made once per checkout

    @Test
    public void aCheckoutSentAgain_answersThePurchaseItMade_andBuysNothingMore() {
        var session = signIn("jdoe");
        var before = PurchaseRepository.BEAN.get().count(new PurchaseCriteria());
        var first = buy(session, "lost-answer", DBReset.FLASH_DRIVE_2GB_ID);

        var again = buy(session, "lost-answer", DBReset.FLASH_DRIVE_2GB_ID);

        assertEquals("the purchase the first one made", first, again);
        assertEquals("one purchase", before + 1, PurchaseRepository.BEAN.get().count(new PurchaseCriteria()));
        var another = buy(session, "another-checkout", DBReset.FLASH_DRIVE_2GB_ID);
        assertNotEquals("another checkout is another purchase", first, another);
    }

    @Test
    public void copiesOfACheckoutArrivingTogether_makeOnePurchase() throws Exception {
        var session = signIn("jdoe");
        var before = PurchaseRepository.BEAN.get().count(new PurchaseCriteria());
        var start = new CountDownLatch(1);
        var ids = new ArrayList<Future<Long>>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                ids.add(pool.submit(() -> {
                    start.await();
                    return buy(session, "together", DBReset.FLASH_DRIVE_2GB_ID);
                }));
            }
            start.countDown();
            for (var id : ids) {
                assertEquals("each copy answers the one purchase", ids.getFirst().get(), id.get());
            }
        }
        assertEquals("one purchase", before + 1, PurchaseRepository.BEAN.get().count(new PurchaseCriteria()));
        assertEquals("with its one item", 1, PurchaseItemRepository.BEAN.get()
                .count(new PurchaseItemCriteria()
                        .withPurchaseId(ids.getFirst().get())));
    }

    @Test
    public void aCheckoutId_isTheUsers_ownOne() {
        var mine = buy(signIn("jdoe"), "shared-id", DBReset.FLASH_DRIVE_2GB_ID);

        var hers = buy(signIn("jroe"), "shared-id", DBReset.FLASH_DRIVE_2GB_ID);

        assertNotEquals("each user's checkout makes their own purchase", mine, hers);
        var purchases = PurchaseRepository.BEAN.get();
        assertNotEquals("bought by each one", purchases.fetchById(mine, null)
                .user()
                .id(), purchases.fetchById(hers, null)
                        .user()
                        .id());
    }

    @Test
    public void aPurchaseWithoutAValidCheckoutId_isRefused_andWritesNothing() {
        var session = signIn("jdoe");
        var before = PurchaseRepository.BEAN.get().count(new PurchaseCriteria());
        for (var checkoutId : new String[] { null, "", "has space", "x".repeat(65) }) {
            var failure = assertThrows(String.valueOf(checkoutId), ApiException.class,
                    () -> buy(session, checkoutId, DBReset.FLASH_DRIVE_2GB_ID));
            assertTrue(String.valueOf(checkoutId), failure.is(Api.Error.INVALID_INPUT));
        }
        assertEquals("nothing written", before, PurchaseRepository.BEAN.get().count(new PurchaseCriteria()));
    }

    private static Long buy(UserSession session, String checkoutId, long productId) {
        return session.actions().run(new PurchaseCreate()
                .withCheckoutId(checkoutId)
                .withLines(List.of(new PurchaseLine(productId, 1))))
                .purchaseId();
    }

    // :: A write runs in its transaction

    /** A write that records a purchase and only then fails. */
    public static final class FailingWrite implements ApiAction<FailingWrite.Outcome> {

        public static final Contract CONTRACT = new Contract();

        /** What it answers. */
        public record Outcome(Long purchaseId, ApiTiming timing) {
        }

        @Override
        public Contract contract() {
            return CONTRACT;
        }

        public static final class Contract extends ActionContract<FailingWrite, Long, Outcome> {

            private Contract() {
                super(HttpMethod.POST, "/failing-write", "test", "Records a purchase, then fails",
                        ActionAnswer.of(Codecs.LONG, Long.class));
                markPublic();
            }

            @Override
            protected void write(ActionRequest request, FailingWrite action) {
                // it takes nothing
            }

            @Override
            protected FailingWrite read(ActionRequest request) {
                return new FailingWrite();
            }

            @Override
            protected Outcome outcome(ApiReply<Long> reply) {
                return new Outcome(reply.body(), reply.timing());
            }
        }

    }

    @Test
    public void aWriteThatFails_leavesNothingBehind() {
        var before = PurchaseRepository.BEAN.get().count(new PurchaseCriteria());

        var registry = new ApiRegistry(StoreTransactions.BEAN::get, token -> null)
                .register(FailingWrite.CONTRACT, FailingWriteImpl::new)
                .requireExactly(List.of(FailingWrite.CONTRACT));

        var failure = assertThrows(ApiException.class, () -> registry.invoker()
                .invoke(FailingWrite.CONTRACT, new FailingWrite(), (String) null, null));
        assertEquals("api.INTERNAL", failure.code());
        assertEquals("nothing written", before, PurchaseRepository.BEAN.get().count(new PurchaseCriteria()));
    }

    /** Writes a purchase, then fails. */
    private static final class FailingWriteImpl implements ApiCall<FailingWrite, Long> {

        FailingWriteImpl(ApiContext context) {
            // nothing of the call to keep
        }

        @Override
        public Long run(FailingWrite action) {
            PurchaseRepository.BEAN.get()
                    .insert(new Purchase()
                            .withUser(new User()
                                    .withId(DBReset.ADMIN_ID))
                            .withBuyDate(OffsetDateTime.now())
                            .withItems(new ArrayList<>()));
            throw new IllegalStateException("failure after writing");
        }
    }

    /** All of the user's purchases, most recent first: one page large enough to hold them. */
    private static List<PurchaseSummary> purchasesOf(UserSession session) {
        return session.actions().run(new PurchasesPageQuery()
                .withPage(1)
                .withPageSize(100))
                .page()
                .items();
    }

}
