package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.HomeScope;

/**
 * Client mirror of {@code HomePresenter} (classId {@value HomeScope#CLASS_ID}).
 * <p>
 * Events: {@link HomeScope}. Note: {@code onOpenProduct} and {@code onOpenReceipt} are NOT in this skeleton —
 * they are triggered via {@link ProductsPanelPresenterClient#onOpenProduct(long)}
 * and {@link PurchasesPanelPresenterClient#onOpenReceipt(long)} respectively,
 * which delegate internally to the Home presenter on the server.
 */
public class HomePresenterClient extends AbstractPresenterClient {

    public static Optional<HomePresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(HomeScope.CLASS_ID, HomePresenterClient.class);
    }

    public static List<HomePresenterClient> getAll(HostClient client) {
        return client.presentersByClass(HomeScope.CLASS_ID, HomePresenterClient.class);
    }

    public HomePresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code HomePresenter.onExit()}. */
    public HostResponse onExit() throws InterruptedException, TimeoutException {
        return submit(HomeScope.ON_EXIT);
    }

    /** Triggers {@code HomePresenter.onOpenCart()}. */
    public HostResponse onOpenCart() throws InterruptedException, TimeoutException {
        return submit(HomeScope.ON_OPEN_CART);
    }

    // :: Scope accessors

    public String nickName() {
        var s = scope();
        return s != null ? s.getString("nickName") : null;
    }

    public int cartItemCount() {
        var s = scope();
        if (s == null) return 0;
        var v = s.getLong("cartItemCount");
        return v != null ? v.intValue() : 0;
    }

    /**
     * Returns the instanceId of the currently active sub-view (e.g., a product or cart view),
     * or {@code null} when the home screen has no active sub-view open.
     */
    public String contentViewId() {
        var s = scope();
        return s != null ? s.getString("contentViewId") : null;
    }

    /**
     * Returns the products panel sub-view as a typed presenter, using the
     * {@code productsPanelViewId} from this presenter's scope.
     */
    public ProductsPanelPresenterClient productPanel() {
        var s = scope();
        if (s == null) throw new IllegalStateException("HomePresenter scope not available");
        var id = s.getString("productsPanelViewId");
        if (id == null) throw new IllegalStateException("productsPanelViewId not present in HomePresenter scope");
        return client.presenterByInstanceId(id, ProductsPanelPresenterClient.class);
    }

    /**
     * Returns the purchases panel sub-view as a typed presenter, using the
     * {@code purchasesPanelViewId} from this presenter's scope.
     */
    public PurchasesPanelPresenterClient purchasesPanel() {
        var s = scope();
        if (s == null) throw new IllegalStateException("HomePresenter scope not available");
        var id = s.getString("purchasesPanelViewId");
        if (id == null) throw new IllegalStateException("purchasesPanelViewId not present in HomePresenter scope");
        return client.presenterByInstanceId(id, PurchasesPanelPresenterClient.class);
    }

    /**
     * Returns the currently active content sub-view as the given typed presenter,
     * using the {@code contentViewId} from this presenter's scope.
     *
     * @throws IllegalStateException if no content view is currently active
     */
    public <T extends AbstractPresenterClient> T contentViewAs(Class<T> type) {
        var id = contentViewId();
        if (id == null) throw new IllegalStateException(
                "No active contentView in HomePresenter — the home screen has no sub-view open");
        return client.presenterByInstanceId(id, type);
    }
}
