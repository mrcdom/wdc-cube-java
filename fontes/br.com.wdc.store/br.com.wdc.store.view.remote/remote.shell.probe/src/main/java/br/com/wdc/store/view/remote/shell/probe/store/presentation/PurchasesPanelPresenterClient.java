package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.home.HomeScopeContract.PurchasesPanelEmitter;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.home.HomeScopeContract.PurchasesPanelState;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.home.structs.PurchaseInfoContract;

/**
 * Client mirror of {@code PurchasesPanelPresenter} (classId {@value PurchasesPanelEmitter#CLASS_ID}).
 * <p>
 * Events: {@link PurchasesPanelEmitter}.
 */
public class PurchasesPanelPresenterClient extends StorePresenterClient {

    public static Optional<PurchasesPanelPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(PurchasesPanelEmitter.CLASS_ID, PurchasesPanelPresenterClient.class);
    }

    public static List<PurchasesPanelPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(PurchasesPanelEmitter.CLASS_ID, PurchasesPanelPresenterClient.class);
    }

    public PurchasesPanelPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code PurchasesPanelPresenter.onOpenReceipt(purchaseId)}. */
    public HostResponse onOpenReceipt(long purchaseId) throws InterruptedException, TimeoutException {
        return send(sink -> new PurchasesPanelEmitter(sink).onOpenReceipt(purchaseId));
    }

    /** Triggers {@code PurchasesPanelPresenter.onPageChange(page)}. */
    public HostResponse onPageChange(int page) throws InterruptedException, TimeoutException {
        return send(sink -> new PurchasesPanelEmitter(sink).onPageChange(page));
    }

    /**
     * Triggers {@code PurchasesPanelPresenter.onItemSizeCapacityChanged(capacity)}. Use this to set how many items the
     * "view" can display — controls the server-side page size.
     */
    public HostResponse onItemSizeCapacityChanged(int capacity)
            throws InterruptedException, TimeoutException {
        return send(sink -> new PurchasesPanelEmitter(sink).onItemSizeCapacityChanged(capacity));
    }

    // :: Scope accessors

    public List<PurchaseInfoContract> purchases() {
        var purchases = state().purchases();
        return purchases != null ? purchases : Collections.emptyList();
    }

    /** The page shown, counted from 1. */
    public int page() {
        var v = state().page();
        return v != null ? v : 1;
    }

    public int pageSize() {
        var v = state().pageSize();
        return v != null ? v : -1;
    }

    public int totalCount() {
        var v = state().totalCount();
        return v != null ? v : 0;
    }

    private PurchasesPanelState state() {
        return new PurchasesPanelState(values());
    }
}
