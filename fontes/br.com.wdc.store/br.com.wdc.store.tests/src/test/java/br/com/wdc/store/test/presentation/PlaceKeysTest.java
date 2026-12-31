package br.com.wdc.store.test.presentation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.CubeKeys;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.codegen.PlaceKeysCheck;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.RootKeys;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductKeys;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * The keys classes: unique prefixes, one keys class per place with the class tree as the place tree, getters that never
 * trust the address, and what a bad address leads to.
 */
public class PlaceKeysTest extends BasePresentationTest {

    private static final Path PRESENTATION_SOURCES = Path.of("../br.com.wdc.store.presentation/src/main/java");

    /**
     * The keys classes (under {@code presenter}; {@code StorageKeys} is another thing), found by their source files: a
     * scan of the classpath would not see the ones never loaded.
     */
    private static List<Class<?>> keysClasses() throws IOException {
        try (var files = Files.walk(PRESENTATION_SOURCES)) {
            return files.filter(f -> f.getFileName().toString().endsWith("Keys.java") && f.toString().contains("/presenter/"))
                    .<Class<?>> map(f -> {
                var name = PRESENTATION_SOURCES.relativize(f).toString().replace('/', '.').replace(".java", "");
                try {
                    return Class.forName(name);
                } catch (ClassNotFoundException caught) {
                    throw new AssertionError(caught);
                }
            }).toList();
        }
    }

    private static Object staticField(Class<?> cls, String name) {
        try {
            var field = cls.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        } catch (ReflectiveOperationException caught) {
            throw new AssertionError(cls.getSimpleName() + " declares no " + name, caught);
        }
    }

    // ── Prefixes, names and tree ───────────────────────────────────────

    @Test
    public void theKeysClassesAreSound() {
        // prefixes of their own, each name once and with its prefix, the intent read by name only by them, and the tree
        PlaceKeysCheck.assertSound(PRESENTATION_SOURCES, StoreApplication.PLACES);
    }

    // ── Tree ───────────────────────────────────────────────────────────

    @Test
    public void eachKeysClass_goesToThePlaceItDeclares() throws Exception {
        for (var keys : keysClasses()) {
            var place = (CubePlace) staticField(keys, "PLACE");
            var instance = (CubeKeys<?>) keys.getConstructor(StoreApplication.class, CubeIntent.class)
                    .newInstance(this.app, new CubeIntent());
            Assert.assertSame(keys.getSimpleName() + ": its instances go to the place it declares", place,
                    instance.place());
        }
    }

    @Test
    public void anAddressResolvesToItsPlaceAndAnUnknownOneToTheRoot() {
        for (var place : StoreApplication.PLACES) {
            Assert.assertSame(place, this.app.placeOf(CubeIntent.parse(place.getName()).getPlace().getName()));
        }
        Assert.assertSame(RootKeys.PLACE, this.app.placeOf("nowhere"));
    }

    // ── Getters ────────────────────────────────────────────────────────

    private Long productIdOf(String query) {
        return new ProductKeys(this.app, CubeIntent.parse("product?" + query)).productId();
    }

    @Test
    public void gettersNeverTrustTheAddress() {
        Assert.assertEquals(Long.valueOf(7), productIdOf("pr-id=7"));
        Assert.assertNull(productIdOf("pr-id=abc"));
        Assert.assertNull(productIdOf("pr-id=-3"));
        Assert.assertNull("ids start at 1", productIdOf("pr-id=0"));
        Assert.assertNull("the old name is no longer read", productIdOf("productId=7"));

        var receipt = new ReceiptKeys(this.app, CubeIntent.parse("receipt?rc-id=x"));
        Assert.assertNull(receipt.purchaseId());
        Assert.assertNull("ids start at 1", new ReceiptKeys(this.app, CubeIntent.parse("receipt?rc-id=0")).purchaseId());
        Assert.assertEquals("an id below 1 leaves the address", "receipt", new ReceiptKeys(this.app,
                CubeIntent.parse("receipt"))
                .withPurchaseId(0L)
                .intent()
                .toString());

        Assert.assertEquals("the address counts from 1, as the panel does", 3, new HomeKeys(this.app,
                CubeIntent.parse("home?hm-page=3"))
                .purchasesPage());
        Assert.assertEquals(1, new HomeKeys(this.app, CubeIntent.parse("home?hm-page=1")).purchasesPage());
        Assert.assertEquals(1, new HomeKeys(this.app, CubeIntent.parse("home?hm-page=-1")).purchasesPage());
        Assert.assertEquals(1, new HomeKeys(this.app, CubeIntent.parse("home?hm-page=x")).purchasesPage());
        Assert.assertEquals(1, new HomeKeys(this.app, CubeIntent.parse("home")).purchasesPage());
        Assert.assertEquals(HomeKeys.MAX_PURCHASES_PAGE,
                new HomeKeys(this.app, CubeIntent.parse("home?hm-page=" + Integer.MAX_VALUE)).purchasesPage());
        Assert.assertEquals("the first page leaves the address", "home", new HomeKeys(this.app,
                CubeIntent.parse("home?hm-page=3"))
                .withPurchasesPage(1)
                .intent()
                .toString());
        Assert.assertFalse("an attribute never comes from the address", receipt.purchaseMade());

        // the default leaves the address
        var keys = new ProductKeys(this.app, CubeIntent.parse("product?pr-id=7"));
        keys.withProductId(null);
        Assert.assertEquals("product", keys.intent().toString());
    }

    // ── Navigation ─────────────────────────────────────────────────────

    private void signIn() {
        new LoginKeys(this.app).flip();
        var loginView = LoginViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
        loginView.scope.onEnter.run("admin", "admin");
    }

    private HomeViewMock home() {
        return HomeViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
    }

    @Test
    public void anAddressWithoutAUsableIdRedirectsToTheHome() {
        signIn();
        for (var address : List.of("product?pr-id=abc", "product", "product?pr-id=0", "receipt?rc-id=-1",
                "receipt?rc-id=0", "receipt", "public", "restricted")) {
            this.app.flip(address);
            Assert.assertNull(address + ": the home shows no inner place", home().scope.content.get());
            Assert.assertSame(address, HomeKeys.PLACE, this.app.lastPlace());
        }
    }

    @Test
    public void theUserIsNotInTheAddress() {
        signIn();

        Assert.assertFalse(this.app.newIntent().toString(), this.app.newIntent().toString().contains("rt-"));
    }

    @Test
    public void thePurchasesPage_isInTheAddress_andAnAddressOpensIt() {
        signIn();
        var panel = home().getPurchasesPanelScope();
        panel.onItemSizeCapacityChanged.run(1);
        Assert.assertFalse("the first page is not named", this.app.newIntent().toString().contains("hm-page"));

        panel.onPageChange.run(2);
        Assert.assertTrue(this.app.newIntent().toString(), this.app.newIntent().toString().contains("hm-page=2"));
        Assert.assertEquals((long) DBReset.ADMIN_FIRST_PURCHASE_ID, panel.purchases.get().get(0).id);

        panel.onPageChange.run(1);
        this.app.flip("home?hm-page=2");
        Assert.assertEquals(Integer.valueOf(2), panel.page.get());
        Assert.assertEquals("the page the address named", (long) DBReset.ADMIN_FIRST_PURCHASE_ID,
                panel.purchases.get().get(0).id);
    }

    @Test
    public void theFirstCapacity_keepsThePageTheAddressAskedFor() {
        signIn();
        var reloaded = new br.com.wdc.store.test.mock.StoreApplicationMock();
        try {
            reloaded.flip("home?hm-page=2");
            new LoginKeys(reloaded).flip();
            var loginView = LoginViewMock.cast(reloaded.viewOf(reloaded.getRootView().scope.content.get()));
            loginView.scope.onEnter.run("admin", "admin");
            reloaded.flip("home?hm-page=2");
            var panel = HomeViewMock.cast(reloaded.viewOf(reloaded.getRootView().scope.content.get()))
                    .getPurchasesPanelScope();
            Assert.assertTrue("nothing loads before the view measures", panel.purchases.get().isEmpty());

            panel.onItemSizeCapacityChanged.run(1);

            Assert.assertEquals(Integer.valueOf(2), panel.page.get());
            Assert.assertEquals((long) DBReset.ADMIN_FIRST_PURCHASE_ID, panel.purchases.get().get(0).id);
        } finally {
            reloaded.release();
        }
    }

    @Test
    public void navigatingFromTheStatePutsTheNamesInTheAddress() {
        signIn();
        new ProductKeys(this.app)
                .withProductId(DBReset.FLASH_DRIVE_2GB_ID)
                .flip();
        var productView = ProductViewMock.cast(this.app.viewOf(home().scope.content.get()));
        Assert.assertEquals((long) DBReset.FLASH_DRIVE_2GB_ID, (long) productView.scope.product.get().id);
        Assert.assertTrue(this.app.newIntent().toString(),
                this.app.newIntent().toString().contains("pr-id=" + DBReset.FLASH_DRIVE_2GB_ID));

        this.app.flip("receipt?rc-id=" + DBReset.ADMIN_SECOND_PURCHASE_ID);
        Assert.assertTrue(this.app.newIntent().toString(),
                this.app.newIntent().toString().contains("rc-id=" + DBReset.ADMIN_SECOND_PURCHASE_ID));
    }
}
