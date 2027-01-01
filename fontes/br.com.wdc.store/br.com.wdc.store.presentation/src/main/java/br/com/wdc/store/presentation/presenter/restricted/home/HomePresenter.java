package br.com.wdc.store.presentation.presenter.restricted.home;

import java.util.List;
import java.util.Objects;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.Delivery;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopeSlot;
import br.com.wdc.store.api.product.ProductStructs;
import br.com.wdc.store.api.product.ProductListQuery;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.api.purchase.PurchasesPageQuery.PurchasePage;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.StorageKeys;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.exception.ProductNotFoundException;
import br.com.wdc.store.presentation.exception.PurchaseNotFoundException;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartManager;
import br.com.wdc.store.presentation.presenter.restricted.home.structs.PurchaseInfo;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductKeys;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptKeys;

public class HomePresenter extends AbstractCubePresenter<StoreApplication, HomeScope> {

    // :: Private Class Fields

    private static final Log LOG = Log.getLogger(HomePresenter.class);

    /** The most purchases one page shows, whatever the view measures: the repository's row cap. */
    public static final int MAX_PAGE_SIZE = 1_000;

    // :: Public Instance Fields

    // :: Internal Instance Fields

    private final ScopeSlot contentSlot;

    private CartManager cart;
    private final HomeScope.ProductsPanelScope productsPanel = new HomeScope.ProductsPanelScope();
    private final HomeScope.PurchasesPanelScope purchasesPanel = new HomeScope.PurchasesPanelScope();
    private ThrowingRunnable onCartCommitListenerRemover;
    private ThrowingRunnable onCartChangeListenerRemover;
    /** The purchase history completes the Home: the Home is drawn without waiting for it. */
    private final Delivery<PurchasePage> purchasesLoad = delivery(this::showPurchases,
            caught -> loadFailed("purchases", caught))
            .complementary();
    private final Delivery<List<ProductInfo>> productsLoad = delivery(this.productsPanel.products::set,
            caught -> loadFailed("products", caught));

    // :: Constructor

    public HomePresenter(StoreApplication app) {
        super(app, new HomeScope());
        this.contentSlot = this::setContent;
        this.onCartCommitListenerRemover = ThrowingRunnable.noop();
        this.onCartChangeListenerRemover = ThrowingRunnable.noop();

        this.scope.onExit.bind(this::onExit);
        this.scope.onOpenCart.bind(this::onOpenCart);

        // The segments' actions: same codes as when each panel had a presenter, now on the segment's own view
        var products = this.productsPanel;
        products.onOpenProduct.bind(this::onOpenProduct);

        var purchases = this.purchasesPanel;
        purchases.onOpenReceipt.bind(this::onOpenReceipt);
        purchases.onPageChange.bind(this::onPageChange);
        purchases.onItemSizeCapacityChanged.bind(this::onItemSizeCapacityChanged);
    }

    // :: Events

    private void onOpenCart() {
        this.clearError();
        new CartKeys(this.app).flip();
    }

    private void onOpenReceipt(Long purchaseId) {
        this.clearError();
        if (purchaseId == null || purchaseId <= 0) {
            this.alertPurchaseIdRequired();
            LOG.warn("onOpenReceipt: {}", this.scope.error.message());
            return;
        }

        try {
            new ReceiptKeys(this.app)
                    .withPurchaseId(purchaseId)
                    .flip();
        } catch (PurchaseNotFoundException caught) {
            this.alertPurchaseNotFound();
            LOG.warn("{}: purchaseId={}", this.scope.error.message(), purchaseId);
        }
    }

    private void onOpenProduct(Long productId) {
        this.clearError();
        if (productId == null || productId <= 0) {
            this.alertProductIdRequired();
            LOG.warn("onOpenProduct: {}", this.scope.error.message());
            return;
        }

        try {
            new ProductKeys(this.app)
                    .withProductId(productId)
                    .flip();
        } catch (ProductNotFoundException caught) {
            this.alertProductNotFound();
            LOG.warn("{}: productId={}", this.scope.error.message(), productId);
        }
    }

    /** Asks first: signing out empties the cart. */
    private void onExit() {
        this.clearError();
        this.app.getDialogs()
                .confirm(this, Messages.homeSignOutQuestion(), this::signOutAnswered);
    }

    private void signOutAnswered(boolean yes) {
        if (yes) {
            this.signOut();
        }
    }

    private void signOut() {
        this.cart.clear();
        // the session first: back to the Home's own panels reloads the purchases, which a user signed out has none of
        this.app.endSession();
        this.setContent(null);

        new LoginKeys(this.app).flip();
    }

    private void onPageChange(Integer page) {
        this.clearError();
        this.changePage(page);
    }

    /**
     * The view tells how many items fit without scrolling. Only reloads when the capacity actually changed: the first
     * capacity keeps the page the address asked for; a later change goes back to the first page.
     */
    private void onItemSizeCapacityChanged(Integer capacity) {
        if (capacity == null) {
            return;
        }
        int newPageSize = Math.max(1, Math.min(capacity, MAX_PAGE_SIZE));
        if (newPageSize != this.purchasesPanel.pageSize.get()) {
            if (this.purchasesPanel.pageSize.get() > 0) {
                this.purchasesPanel.page.set(1);
            }
            this.purchasesPanel.pageSize.set(newPageSize);
            this.loadPurchases();
        }
    }

    // :: Cube API

    @Override
    public void release() {
        this.app.setCart(null);

        this.onCartCommitListenerRemover.run();
        this.onCartCommitListenerRemover = ThrowingRunnable.noop();

        this.onCartChangeListenerRemover.run();
        this.onCartChangeListenerRemover = ThrowingRunnable.noop();
    }

    @Override
    public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
        var keys = new HomeKeys(this.app, intent);

        if (initialization) {
            this.scope.nickName.set(this.app.getSubject().getNickName());

            this.scope.productsPanel.set(this.productsPanel);
            this.loadProducts();

            // The purchases load once its view measures how many fit (onItemSizeCapacityChanged)
            this.scope.purchasesPanel.set(this.purchasesPanel);

            this.cart = new CartManager();
            this.restoreCart();
            this.onCartCommitListenerRemover = this.cart.addCommitListener(this::onCartCommited);
            this.onCartChangeListenerRemover = this.cart.addChangeListener(this::onCartChanged);
            this.app.setCart(this.cart);
            this.scope.cartItemCount.set(this.cart.getItemCount());
        }

        // read on every navigation: a presenter reused by place may be offered another slot
        keys.showInParent(this.scope);

        // The page the address asks for: the panel loads it now, or once its view tells its capacity
        this.restorePage(keys.purchasesPage());

        if (deepest) {
            this.setContent(null);
        } else {
            keys.withParentSlot(this.contentSlot);
        }

        return true;
    }

    @Override
    public void publishParameters(CubeIntent intent) {
        new HomeKeys(this.app, intent).withPurchasesPage(this.purchasesPanel.page.get());
    }

    // :: Cart

    private void onCartCommited() {
        this.loadProducts();
        this.changePage(1);
    }

    private void onCartChanged() {
        this.scope.cartItemCount.set(this.cart.getItemCount());
        this.saveCart();
    }

    /** Restores the cart the session kept: a page reload starts the application again, not the session. */
    private void restoreCart() {
        var snapshot = CartManager.Snapshot.parse(this.app.clientSessionStore().get(StorageKeys.CART));
        if (snapshot == null || !Objects.equals(snapshot.userId(), this.app.getSubject().getId())) {
            return;
        }
        for (var entry : snapshot.quantities().entrySet()) {
            try {
                var product = this.app.actions()
                        .run(new ProductQuery()
                                .withProductId(entry.getKey()))
                        .product();
                this.cart.addProduct(ProductInfo.of(product), entry.getValue());
            } catch (ApiException caught) {
                if (caught.is(Api.Error.SESSION_EXPIRED)) {
                    throw caught;
                }
                if (caught.is(ProductStructs.Error.NOT_FOUND)) {
                    LOG.info("restoreCart: product {} is no longer available", entry.getKey());
                } else {
                    // the cart is a convenience: a product that cannot be read now does not keep the user out of
                    // the Home
                    LOG.warn("restoreCart: product {} could not be read: {}", entry.getKey(), caught.code());
                }
            } catch (RuntimeException caught) {
                LOG.warn("restoreCart: product {} could not be read: {}", entry.getKey(), caught.toString());
            }
        }
    }

    /** Keeps the cart for a reload, under its user's id; with no user signed in, what is kept stays as it is. */
    private void saveCart() {
        var subject = this.app.getSubject();
        if (subject == null) {
            return;
        }
        var store = this.app.clientSessionStore();
        if (this.cart.getSize() == 0) {
            store.remove(StorageKeys.CART);
        } else {
            var snapshot = this.cart.snapshot(subject.getId());
            store.set(StorageKeys.CART, snapshot.format());
        }
    }

    // :: Messages

    /** What the last action complained about is over when the user does something else. */
    private void clearError() {
        this.scope.error.clear();
    }

    private void alertProductNotFound() {
        this.scope.error.set(3, Messages.errorHomeProductNotFound());
    }

    private void alertPurchaseNotFound() {
        this.scope.error.set(5, Messages.errorHomeReceiptNotFound());
    }

    private void alertProductIdRequired() {
        this.scope.error.set(6, Messages.errorHomeProductRequired());
    }

    private void alertPurchaseIdRequired() {
        this.scope.error.set(7, Messages.errorHomeReceiptRequired());
    }

    // :: Slots

    private void setContent(Scope content) {
        if (this.scope.content.get() != content) {
            this.scope.content.set(content);

            // Back to the home's own panels: reload the purchases
            if (content == null) {
                this.loadPurchases();
            }
        }
    }

    // :: Purchases panel

    /**
     * The page the address asks for. Loaded now if it changed and the view already told its capacity; otherwise with
     * the first capacity.
     */
    private void restorePage(int page) {
        var requested = Math.max(1, Math.min(page, HomeKeys.MAX_PURCHASES_PAGE));
        if (requested == this.purchasesPanel.page.get()) {
            return;
        }
        this.purchasesPanel.page.set(requested);
        if (this.purchasesPanel.pageSize.get() > 0) {
            this.loadPurchases();
        }
    }

    private void changePage(Integer page) {
        if (page == null) {
            return;
        }
        this.purchasesPanel.page.set(Math.max(1, Math.min(page, HomeKeys.MAX_PURCHASES_PAGE)));
        this.loadPurchases();
    }

    /**
     * The purchases page, once the panel told how many fit ({@link #onItemSizeCapacityChanged}); before that there is no
     * page to load, and the panel's first measure loads it. It loads off the turn of the actions: the Home keeps
     * answering, and only the page asked last is shown.
     */
    private void loadPurchases() {
        var panel = this.purchasesPanel;
        if (panel.pageSize.get() <= 0 || this.app.getSubject() == null) {
            return;
        }
        var call = new PurchasesPageQuery()
                .withPage(panel.page.get())
                .withPageSize(panel.pageSize.get());
        var actions = this.app.actions();
        // a page past the last one (the panel's capacity changed, or purchases went) comes back as the last one, and
        // with no purchase at all as the first: the page shown is the one answered
        this.purchasesLoad.start(() -> actions.run(call)
                .page());
    }

    /** The client told another time zone: the days of the purchases are made in it, so the page is read again. */
    public void timeZoneChanged() {
        this.loadPurchases();
    }

    private void showPurchases(PurchasePage result) {
        var panel = this.purchasesPanel;
        var zone = this.app.clock()
                .getZone();
        panel.page.set(result.page());
        panel.totalCount.set((int) Math.min(result.totalItems(), Integer.MAX_VALUE));
        panel.purchases.set(result.items()
                .stream()
                .map(purchase -> PurchaseInfo.of(purchase, zone))
                .toList());
    }

    // :: Products panel

    /** The products, off the turn of the actions: the Home shows up, and the list once it comes. */
    private void loadProducts() {
        var actions = this.app.actions();
        this.productsLoad.start(() -> actions.run(new ProductListQuery()
                .withLimit(1000))
                .products()
                .stream()
                .map(ProductInfo::of)
                .toList());
    }

    /** A load that failed leaves the panel as it was; an expired session still signs the user out. */
    private static void loadFailed(String what, Exception caught) throws Exception {
        if (caught instanceof ApiException failure && failure.is(Api.Error.SESSION_EXPIRED)) {
            throw failure;
        }
        LOG.error("Failed to load " + what, caught);
    }

}
