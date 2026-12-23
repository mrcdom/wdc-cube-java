package br.com.wdc.store.test;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.Assert;
import org.junit.Test;

import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.CubeKeys;
import br.com.wdc.framework.cube.CubePlace;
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

    // ── Prefixes ───────────────────────────────────────────────────────

    @Test
    public void prefixesAreTwoLettersUniqueAndEveryNameStartsWithItsOwn() throws Exception {
        var keysClasses = keysClasses();
        Assert.assertTrue("keys classes not found under " + PRESENTATION_SOURCES.toAbsolutePath(),
                keysClasses.size() >= 4);

        var prefixes = new LinkedHashMap<Class<?>, String>();
        for (var cls : keysClasses) {
            var prefix = (String) staticField(cls, "PREFIX");
            Assert.assertTrue(cls.getSimpleName() + ": the prefix must be two lowercase letters, was '" + prefix + "'",
                    Pattern.matches("[a-z]{2}", prefix));
            prefixes.put(cls, prefix);
        }
        Assert.assertEquals("prefixes used by more than one keys class: " + prefixes,
                prefixes.size(), new HashSet<>(prefixes.values()).size());

        // every name a keys class declares, in its P and A tables, starts with its own prefix
        for (var cls : keysClasses) {
            for (var table : cls.getDeclaredClasses()) {
                for (var field : table.getDeclaredFields()) {
                    if (field.getType() == String.class && Modifier.isStatic(field.getModifiers())) {
                        field.setAccessible(true);
                        var name = (String) field.get(null);
                        Assert.assertTrue(cls.getSimpleName() + ": '" + name + "' does not start with its prefix",
                                name.startsWith(prefixes.get(cls) + "-"));
                    }
                }
            }
        }
    }

    @Test
    public void aNameIsOnceInItsTable() throws Exception {
        // two names alike in P (or in A) would read and write the same entry of the intent
        for (var cls : keysClasses()) {
            for (var table : cls.getDeclaredClasses()) {
                var seen = new HashMap<String, String>();
                for (var field : table.getDeclaredFields()) {
                    if (field.getType() == String.class && Modifier.isStatic(field.getModifiers())) {
                        field.setAccessible(true);
                        var name = (String) field.get(null);
                        var other = seen.put(name, field.getName());
                        Assert.assertNull(cls.getSimpleName() + "." + table.getSimpleName() + ": " + field.getName()
                                + " and " + other + " are both '" + name + "'", other);
                    }
                }
            }
        }
    }

    /** A read or a write of the intent by name, and the name it gives. */
    private static final Pattern INTENT_BY_NAME = Pattern.compile(
            "\\.(?:get|set|remove)(Parameter|Attribute|Slot)\\w*\\(\\s*([^,)]*)");

    @Test
    public void onlyTheKeysClassesUseTheIntentByName_andOnlyWithTheirTables() throws IOException {
        try (var files = Files.walk(PRESENTATION_SOURCES)) {
            for (var file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                var source = Files.readString(file);
                var keys = file.getFileName().toString().endsWith("Keys.java") && file.toString().contains("/presenter/");
                var found = INTENT_BY_NAME.matcher(source);
                while (found.find()) {
                    var where = PRESENTATION_SOURCES.relativize(file) + ": ." + found.group(0).trim().substring(1);
                    Assert.assertTrue(where + " — only a keys class reads or writes the intent by name", keys);
                    var table = found.group(1).equals("Parameter") ? "P." : "A.";
                    Assert.assertTrue(where + " — the name comes from its " + table.charAt(0) + " table",
                            found.group(2).trim().matches(Pattern.quote(table) + "[A-Z][A-Z0-9_]*"));
                }
            }
        }
    }

    // ── Tree ───────────────────────────────────────────────────────────

    @Test
    public void eachPlaceIsDeclaredByOneKeysClassChildOfTheKeysOfItsParent() throws Exception {
        var placeOf = new HashMap<Class<?>, CubePlace>();
        for (var cls : keysClasses()) {
            Assert.assertTrue(cls.getSimpleName() + " does not extend CubeKeys", CubeKeys.class.isAssignableFrom(cls));
            placeOf.put(cls, (CubePlace) staticField(cls, "PLACE"));
        }

        Assert.assertEquals("a place declared by more than one keys class",
                placeOf.size(), new HashSet<>(placeOf.values()).size());
        Assert.assertEquals("every keys class is in StoreApplication.PLACES, which loads them",
                new HashSet<>(StoreApplication.PLACES), new HashSet<>(placeOf.values()));

        for (Map.Entry<Class<?>, CubePlace> e : placeOf.entrySet()) {
            var keys = e.getKey();
            var place = e.getValue();
            if (keys == RootKeys.class) {
                Assert.assertNull("the root keys declare the root", place.getParent());
            } else {
                Assert.assertSame(keys.getSimpleName() + ": its place must be a child of the place of the keys it extends",
                        placeOf.get(keys.getSuperclass()), place.getParent());
            }
            var instance = (CubeKeys<?>) keys.getConstructor(StoreApplication.class, CubeIntent.class)
                    .newInstance(this.app, new CubeIntent());
            Assert.assertSame(keys.getSimpleName() + ": its instances go to the place it declares", place,
                    instance.place());
        }
    }

    @Test
    public void anAddressResolvesToItsPlaceAndAnUnknownOneToTheRoot() {
        for (var place : StoreApplication.PLACES) {
            Assert.assertSame(place, this.app.resolvePlace(CubeIntent.parse(place.getName()).getPlace()));
        }
        Assert.assertSame(RootKeys.PLACE, this.app.resolvePlace(CubeIntent.parse("nowhere").getPlace()));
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

        Assert.assertEquals(3, new HomeKeys(this.app, CubeIntent.parse("home?hm-page=3")).purchasesPage());
        Assert.assertEquals(0, new HomeKeys(this.app, CubeIntent.parse("home?hm-page=-1")).purchasesPage());
        Assert.assertEquals(0, new HomeKeys(this.app, CubeIntent.parse("home?hm-page=x")).purchasesPage());
        Assert.assertEquals(HomeKeys.MAX_PURCHASES_PAGE,
                new HomeKeys(this.app, CubeIntent.parse("home?hm-page=" + Integer.MAX_VALUE)).purchasesPage());
        Assert.assertEquals("the first page leaves the address", "home", new HomeKeys(this.app,
                CubeIntent.parse("home?hm-page=3"))
                .withPurchasesPage(0)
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
            Assert.assertSame(address, HomeKeys.PLACE, this.app.getLastPlace());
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

        panel.onPageChange.run(1);
        Assert.assertTrue(this.app.newIntent().toString(), this.app.newIntent().toString().contains("hm-page=1"));
        Assert.assertEquals((long) DBReset.ADMIN_FIRST_PURCHASE_ID, panel.purchases.get().get(0).id);

        panel.onPageChange.run(0);
        this.app.flip("home?hm-page=1");
        Assert.assertEquals(Integer.valueOf(1), panel.page.get());
        Assert.assertEquals("the page the address named", (long) DBReset.ADMIN_FIRST_PURCHASE_ID,
                panel.purchases.get().get(0).id);
    }

    @Test
    public void theFirstCapacity_keepsThePageTheAddressAskedFor() {
        signIn();
        var reloaded = new br.com.wdc.store.test.mock.StoreApplicationMock();
        try {
            reloaded.flip("home?hm-page=1");
            new LoginKeys(reloaded).flip();
            var loginView = LoginViewMock.cast(reloaded.viewOf(reloaded.getRootView().scope.content.get()));
            loginView.scope.onEnter.run("admin", "admin");
            reloaded.flip("home?hm-page=1");
            var panel = HomeViewMock.cast(reloaded.viewOf(reloaded.getRootView().scope.content.get()))
                    .getPurchasesPanelScope();
            Assert.assertTrue("nothing loads before the view measures", panel.purchases.get().isEmpty());

            panel.onItemSizeCapacityChanged.run(1);

            Assert.assertEquals(Integer.valueOf(1), panel.page.get());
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
