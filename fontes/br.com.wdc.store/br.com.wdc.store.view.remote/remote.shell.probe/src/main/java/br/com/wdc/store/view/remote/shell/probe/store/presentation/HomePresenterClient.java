package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.home.HomeScopeContract;

/**
 * Client mirror of {@code HomePresenter} (classId {@value HomeScopeContract.HomeEmitter#CLASS_ID}).
 * <p>
 * Events: {@link HomeScopeContract.HomeEmitter}. Note: {@code onOpenProduct} and {@code onOpenReceipt} are NOT in this skeleton —
 * they are triggered via {@link ProductsPanelPresenterClient#onOpenProduct(long)}
 * and {@link PurchasesPanelPresenterClient#onOpenReceipt(long)} respectively,
 * which delegate internally to the Home presenter on the server.
 */
public class HomePresenterClient extends StorePresenterClient {

    public static Optional<HomePresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(HomeScopeContract.HomeEmitter.CLASS_ID, HomePresenterClient.class);
    }

    public static List<HomePresenterClient> getAll(HostClient client) {
        return client.presentersByClass(HomeScopeContract.HomeEmitter.CLASS_ID, HomePresenterClient.class);
    }

    public HomePresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /**
     * Triggers {@code HomePresenter.onExit()}: the application asks first, and signs out only on the confirmation's
     * yes ({@link ConfirmPresenterClient#onYes()}).
     */
    public HostResponse onExit() throws InterruptedException, TimeoutException {
        return send(sink -> new HomeScopeContract.HomeEmitter(sink).onExit());
    }

    /** Triggers {@code HomePresenter.onOpenCart()}. */
    public HostResponse onOpenCart() throws InterruptedException, TimeoutException {
        return send(sink -> new HomeScopeContract.HomeEmitter(sink).onOpenCart());
    }

    // :: Scope accessors

    public String nickName() {
        return state().nickName();
    }

    public int cartItemCount() {
        var v = state().cartItemCount();
        return v != null ? v : 0;
    }

    /**
     * Returns the instanceId of the currently active sub-view (e.g., a product or cart view),
     * or {@code null} when the home screen has no active sub-view open.
     */
    public String contentViewId() {
        return state().contentViewId();
    }

    /**
     * Returns the products panel sub-view as a typed presenter, using the
     * {@code productsPanelViewId} from this presenter's scope.
     */
    public ProductsPanelPresenterClient productPanel() {
        var id = requiredState().productsPanelViewId();
        if (id == null) throw new IllegalStateException("productsPanelViewId not present in HomePresenter scope");
        return client.presenterByInstanceId(id, ProductsPanelPresenterClient.class);
    }

    /**
     * Returns the purchases panel sub-view as a typed presenter, using the
     * {@code purchasesPanelViewId} from this presenter's scope.
     */
    public PurchasesPanelPresenterClient purchasesPanel() {
        var id = requiredState().purchasesPanelViewId();
        if (id == null) throw new IllegalStateException("purchasesPanelViewId not present in HomePresenter scope");
        return client.presenterByInstanceId(id, PurchasesPanelPresenterClient.class);
    }

    /**
     * Returns the currently active content sub-view as the given typed presenter,
     * using the {@code contentViewId} from this presenter's scope.
     *
     * @throws IllegalStateException if no content view is currently active
     */
    public <T extends StorePresenterClient> T contentViewAs(Class<T> type) {
        var id = contentViewId();
        if (id == null) throw new IllegalStateException(
                "No active contentView in HomePresenter — the home screen has no sub-view open");
        return client.presenterByInstanceId(id, type);
    }

    private HomeScopeContract.HomeState state() {
        return new HomeScopeContract.HomeState(values());
    }

    private HomeScopeContract.HomeState requiredState() {
        var values = values();
        if (values == null) throw new IllegalStateException("HomePresenter scope not available");
        return new HomeScopeContract.HomeState(values);
    }
}
