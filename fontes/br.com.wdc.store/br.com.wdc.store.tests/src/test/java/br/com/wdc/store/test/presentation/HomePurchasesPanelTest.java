package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.junit.Test;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemCriteria;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemRepository;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.presentation.presenter.restricted.home.HomePresenter;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope.PurchasesPanelScope;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.CartViewMock;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.mock.viewimpl.ReceiptViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * The Home's purchases panel: which page of the user's statement it shows, as the view tells how many purchases it
 * fits, the user turns the page and the address asks for one. The seed gives admin two purchases.
 */
public class HomePurchasesPanelTest extends BasePresentationTest {

    private HomeViewMock home() {
        return HomeViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
    }

    private PurchasesPanelScope panel() {
        return home().getPurchasesPanelScope();
    }

    private void signInAsAdmin() {
        new LoginKeys(this.app).flip();
        var login = LoginViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
        login.scope.userName.set("admin");
        login.scope.onEnter.run("admin", "admin");
        home();
    }

    private static Set<Long> seededPurchases() {
        return Set.of(DBReset.ADMIN_FIRST_PURCHASE_ID, DBReset.ADMIN_SECOND_PURCHASE_ID);
    }

    private static Set<Long> idsOf(PurchasesPanelScope panel) {
        return panel.purchases.get()
                .stream()
                .map(purchase -> purchase.id)
                .collect(Collectors.toSet());
    }

    private static LocalDate dayOf(long purchaseId, ZoneId zone) {
        return PurchaseRepository.BEAN.get()
                .fetchById(purchaseId, null)
                .buyDate()
                .atZoneSameInstant(zone)
                .toLocalDate();
    }

    /**
     * Each row of the panel shows its purchase as stored: its day in the client's time zone, its total and the name of
     * each item bought.
     */
    @Test
    public void eachPurchaseOfThePanel_showsItsDate_itsTotal_andWhatWasBought() {
        signInAsAdmin();
        panel().onItemSizeCapacityChanged.run(10);

        var shown = panel().purchases.get();
        assertEquals(seededPurchases(), idsOf(panel()));
        for (var info : shown) {
            var purchase = PurchaseRepository.BEAN.get()
                    .fetchById(info.id, null);
            var items = PurchaseItemRepository.BEAN.get()
                    .fetch(new PurchaseItemCriteria()
                            .withPurchaseId(info.id));
            assertEquals("purchase " + info.id, dayOf(info.id, this.app.clock()
                    .getZone()), info.date);
            assertEquals("purchase " + info.id, items.stream()
                    .mapToDouble(item -> item.price() * item.amount())
                    .sum(), info.total, 1e-9);
            assertEquals("one name per item: " + info.items, items.size(), info.items.size());
            assertTrue(String.valueOf(info.items), info.items.stream()
                    .noneMatch(String::isBlank));
        }
        assertTrue("the most recent first", !shown.get(0).date.isBefore(shown.get(1).date));
    }

    /**
     * The client tells another time zone after the Home loaded: the page is read again, and each purchase's day is made
     * in the new zone (a day apart from the first one here, whatever the hour).
     */
    @Test
    public void anotherTimeZone_makesThePurchasesDaysInIt() {
        var west = ZoneId.of("Pacific/Pago_Pago");
        var east = ZoneId.of("Pacific/Kiritimati");
        this.app.setClientLocale(new ClientLocale(null, west.getId()));
        signInAsAdmin();
        panel().onItemSizeCapacityChanged.run(10);
        for (var info : panel().purchases.get()) {
            assertEquals("purchase " + info.id, dayOf(info.id, west), info.date);
        }

        this.app.setClientLocale(new ClientLocale(null, east.getId()));

        for (var info : panel().purchases.get()) {
            assertEquals("purchase " + info.id, dayOf(info.id, east), info.date);
            assertFalse("purchase " + info.id, dayOf(info.id, west).equals(info.date));
        }
    }

    /** A capacity that changes after the first starts the panel over on its first page, in the same order. */
    @Test
    public void aCapacityThatChangesAfterTheFirst_startsOverOnTheFirstPage() {
        signInAsAdmin();
        new HomeKeys(this.app)
                .withPurchasesPage(2)
                .flip();

        var panel = panel();
        assertEquals("the page the address asked for", Integer.valueOf(2), panel.page.get());
        assertTrue("how many fit is not known yet", panel.purchases.get()
                .isEmpty());

        panel.onItemSizeCapacityChanged.run(1);

        assertEquals(Integer.valueOf(1), panel.pageSize.get());
        assertEquals("the first capacity does not turn the page", Integer.valueOf(2), panel.page.get());
        assertEquals(Integer.valueOf(2), panel.totalCount.get());
        var onTheSecondPage = panel.purchases.get()
                .get(0).id;

        // a view that now fits more starts over: the page it was on means something else
        panel.onItemSizeCapacityChanged.run(2);

        assertEquals(Integer.valueOf(2), panel.pageSize.get());
        assertEquals(Integer.valueOf(1), panel.page.get());
        assertEquals(seededPurchases(), idsOf(panel));
        assertEquals("the same order, cut in pages", onTheSecondPage, panel.purchases.get()
                .get(1).id);
    }

    /**
     * Once the capacity is known, the page an address names is loaded, also when the address is of a place inside the
     * Home; an address without a page is the first one.
     */
    @Test
    public void onceTheCapacityIsKnown_thePageOfAnAddress_isLoaded_evenWhenTheAddressIsOfAPlaceInsideTheHome() {
        signInAsAdmin();
        panel().onItemSizeCapacityChanged.run(1);
        assertEquals(Integer.valueOf(1), panel().page.get());
        var onTheFirstPage = panel().purchases.get()
                .get(0).id;

        // the address of a product, with the page of the panel behind it
        new ProductKeys(this.app)
                .withProductId(DBReset.WILSON_BALL_ID)
                .withPurchasesPage(2)
                .flip();

        assertEquals((long) DBReset.WILSON_BALL_ID,
                (long) ProductViewMock.cast(this.app.viewOf(home().scope.content.get())).scope.product.get().id);
        assertEquals(Integer.valueOf(2), panel().page.get());
        var onTheSecondPage = panel().purchases.get()
                .get(0).id;
        assertEquals(seededPurchases(), Set.of(onTheFirstPage, onTheSecondPage));

        new HomeKeys(this.app)
                .withPurchasesPage(1)
                .flip();

        assertEquals(Integer.valueOf(1), panel().page.get());
        assertEquals(onTheFirstPage, panel().purchases.get()
                .get(0).id);
    }

    /** A page just past the end is the last one, with its purchases. */
    @Test
    public void aPageJustPastTheEnd_isTheLastOne_withItsPurchases() {
        signInAsAdmin();
        var panel = panel();

        // two purchases, one per page: pages 1 and 2
        panel.onItemSizeCapacityChanged.run(1);
        panel.onPageChange.run(3);
        assertEquals(Integer.valueOf(2), panel.page.get());
        assertEquals(1, panel.purchases.get()
                .size());

        // two purchases, two per page: page 1 alone
        panel.onItemSizeCapacityChanged.run(2);
        panel.onPageChange.run(2);
        assertEquals(Integer.valueOf(1), panel.page.get());
        assertEquals(2, panel.purchases.get()
                .size());
        assertEquals(Integer.valueOf(2), panel.totalCount.get());
    }

    /** With no purchase at all, a page asked past the end is the first, empty. */
    @Test
    public void withNoPurchase_aPagePastTheEnd_isTheFirst() {
        new LoginKeys(this.app).flip();
        var login = LoginViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
        login.scope.userName.set("jdoe");
        login.scope.onEnter.run("jdoe", "jdoe");
        var panel = panel();

        panel.onItemSizeCapacityChanged.run(1);
        panel.onPageChange.run(4);

        assertEquals(Integer.valueOf(1), panel.page.get());
        assertTrue(panel.purchases.get()
                .isEmpty());
        assertEquals(Integer.valueOf(0), panel.totalCount.get());
    }

    /** A page or a capacity that did not come changes nothing; a page below the first is the first. */
    @Test
    public void aPageOrACapacityThatDidNotCome_changesNothing_andOneBelowTheFirst_isTheFirst() {
        signInAsAdmin();
        var panel = panel();

        panel.onItemSizeCapacityChanged.run(1);
        var before = panel.pageSize.get();
        panel.onItemSizeCapacityChanged.run(null);
        assertEquals("a capacity the view did not name changes nothing", before, panel.pageSize.get());

        panel.onPageChange.run(2);
        assertEquals(Integer.valueOf(2), panel.page.get());
        panel.onPageChange.run(null);
        assertEquals("a page the view did not name changes nothing", Integer.valueOf(2), panel.page.get());

        panel.onPageChange.run(-3);
        assertEquals(Integer.valueOf(1), panel.page.get());
        assertEquals(1, panel.purchases.get()
                .size());

        panel.onItemSizeCapacityChanged.run(-5);
        assertEquals("a view fits one purchase at least", Integer.valueOf(1), panel.pageSize.get());
    }

    /** The purchases are read again when the Home's content goes back to empty, not on every navigation that ends there. */
    @Test
    public void thePurchasesAreReadAgain_whenTheUserComesBackToTheHome_notOnEveryNavigationToIt() {
        signInAsAdmin();
        panel().onItemSizeCapacityChanged.run(1);

        var reads = new AtomicInteger();
        this.intercepts.around(PurchasesPageQuery.class, (action, next) -> {
            reads.incrementAndGet();
            return next.run(action);
        });

        // the Home again, its content already empty
        new HomeKeys(this.app).flip();
        assertEquals(0, reads.get());

        // back from a product
        home().getProductsPanelScope().onOpenProduct.run(DBReset.WILSON_BALL_ID);
        assertEquals(0, reads.get());
        new HomeKeys(this.app).flip();
        assertEquals(1, reads.get());
    }

    /** A load of the purchases that fails goes to the log: the user did nothing, so no toast, and the panel keeps what it had. */
    @Test
    public void aLoadThatFails_leavesThePanelAsItWas_withNoToast() {
        signInAsAdmin();
        var panel = panel();
        panel.onItemSizeCapacityChanged.run(1);
        var shown = panel.purchases.get();
        var root = this.app.getRootView().scope;
        var errors = root.errorSeq.get();

        this.intercepts.around(PurchasesPageQuery.class, (action, next) -> {
            throw new ApiException(Api.Error.UNAVAILABLE);
        });
        panel.onPageChange.run(2);

        assertEquals(shown, panel.purchases.get());
        assertEquals("no toast", errors, root.errorSeq.get());
        assertNull(root.errorMessage.get());
    }

    /** After buying, the panel is back on its first page, with the new purchase on top. */
    @Test
    public void afterBuying_thePanelIsBackOnItsFirstPage_withTheNewPurchaseOnTop() {
        signInAsAdmin();
        panel().onItemSizeCapacityChanged.run(1);
        panel().onPageChange.run(2);
        assertEquals(Integer.valueOf(2), panel().page.get());

        home().getProductsPanelScope().onOpenProduct.run(DBReset.THREAD_SEAL_TAPE_ID);
        ProductViewMock.cast(this.app.viewOf(home().scope.content.get())).scope.onAddToCart.run(2);
        CartViewMock.cast(this.app.viewOf(home().scope.content.get())).scope.onBuy.run();
        ReceiptViewMock.cast(this.app.viewOf(home().scope.content.get()));

        var panel = panel();
        assertEquals(Integer.valueOf(1), panel.page.get());
        assertEquals(Integer.valueOf(3), panel.totalCount.get());
        assertEquals(1, panel.purchases.get()
                .size());
        assertFalse("the purchase just made is the most recent", seededPurchases().contains(panel.purchases.get()
                .get(0).id));
    }

    /** A page far beyond any statement, in the address, shows the last page that exists, and the address follows it. */
    @Test
    public void aPageFarBeyondAnyStatement_inTheAddress_showsTheLastPageThatExists() {
        signInAsAdmin();
        panel().onItemSizeCapacityChanged.run(1);

        // an address is whatever the user types
        assertTrue(this.app.flip("home?hm-page=" + Integer.MAX_VALUE));

        assertEquals("two purchases, one per page: the second page is the last", Integer.valueOf(2), panel().page
                .get());
        assertEquals(1, panel().purchases.get()
                .size());
        assertEquals(Integer.valueOf(2), panel().totalCount.get());

        // and the address the application publishes from now on is one it can open again
        assertEquals(2, new HomeKeys(this.app, this.app.newIntent()).purchasesPage());
    }

    /** A page or a capacity far beyond any statement, from the view, is brought back to what the panel takes. */
    @Test
    public void aPageOrACapacityFarBeyondAnyStatement_fromTheView_isBroughtBackToWhatThePanelTakes() {
        signInAsAdmin();

        panel().onItemSizeCapacityChanged.run(Integer.MAX_VALUE);

        assertEquals(Integer.valueOf(HomePresenter.MAX_PAGE_SIZE), panel().pageSize.get());
        assertEquals(seededPurchases(), idsOf(panel()));

        panel().onPageChange.run(Integer.MAX_VALUE);

        assertEquals("both purchases fit the first page: it is the last one", Integer.valueOf(1), panel().page.get());
        assertEquals(seededPurchases(), idsOf(panel()));
        assertNull(home().scope.error.get());
        assertNull(this.app.getRootView().scope.errorMessage.get());
    }
}
