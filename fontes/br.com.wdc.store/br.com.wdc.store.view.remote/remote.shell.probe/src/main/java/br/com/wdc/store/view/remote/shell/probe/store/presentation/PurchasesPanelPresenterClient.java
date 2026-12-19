package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.PurchasesPanelScope;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.Structs;

/**
 * Client mirror of {@code PurchasesPanelPresenter} (classId {@value PurchasesPanelScope#CLASS_ID}).
 * <p>
 * Events: {@link PurchasesPanelScope}.
 */
public class PurchasesPanelPresenterClient extends StorePresenterClient {

    public static Optional<PurchasesPanelPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(PurchasesPanelScope.CLASS_ID, PurchasesPanelPresenterClient.class);
    }

    public static List<PurchasesPanelPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(PurchasesPanelScope.CLASS_ID, PurchasesPanelPresenterClient.class);
    }

    public PurchasesPanelPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code PurchasesPanelPresenter.onOpenReceipt(purchaseId)}. */
    public HostResponse onOpenReceipt(long purchaseId) throws InterruptedException, TimeoutException {
        return send(sink -> PurchasesPanelScope.onOpenReceipt(sink, purchaseId));
    }

    /** Triggers {@code PurchasesPanelPresenter.onPageChange(page)}. */
    public HostResponse onPageChange(int page) throws InterruptedException, TimeoutException {
        return send(sink -> PurchasesPanelScope.onPageChange(sink, page));
    }

    /**
     * Triggers {@code PurchasesPanelPresenter.onItemSizeCapacityChanged(capacity)}. Use this to set how many items the
     * "view" can display — controls the server-side page size.
     */
    public HostResponse onItemSizeCapacityChanged(int capacity)
            throws InterruptedException, TimeoutException {
        return send(sink -> PurchasesPanelScope.onItemSizeCapacityChanged(sink, capacity));
    }

    // :: Scope accessors

    public List<Structs.PurchaseInfo> purchases() {
        var purchases = state().purchases();
        return purchases != null ? purchases : Collections.emptyList();
    }

    public int page() {
        var v = state().page();
        return v != null ? v : 0;
    }

    public int pageSize() {
        var v = state().pageSize();
        return v != null ? v : -1;
    }

    public int totalCount() {
        var v = state().totalCount();
        return v != null ? v : 0;
    }

    private PurchasesPanelScope.State state() {
        return new PurchasesPanelScope.State(values());
    }
}
