package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.PurchasesPanelScope;

/**
 * Client mirror of {@code PurchasesPanelPresenter} (classId {@value PurchasesPanelScope#CLASS_ID}).
 * <p>
 * Events: {@link PurchasesPanelScope}.
 */
public class PurchasesPanelPresenterClient extends AbstractPresenterClient {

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
        field(PurchasesPanelScope.P_PURCHASE_ID, purchaseId);
        return submit(PurchasesPanelScope.ON_OPEN_RECEIPT);
    }

    /** Triggers {@code PurchasesPanelPresenter.onPageChange(page)}. */
    public HostResponse onPageChange(int page) throws InterruptedException, TimeoutException {
        field(PurchasesPanelScope.P_PAGE, page);
        return submit(PurchasesPanelScope.ON_PAGE_CHANGE);
    }

    /**
     * Triggers {@code PurchasesPanelPresenter.onItemSizeCapacityChanged(capacity)}. Use this to set how many items the
     * "view" can display — controls the server-side page size.
     */
    public HostResponse onItemSizeCapacityChanged(int capacity)
            throws InterruptedException, TimeoutException {
        field(PurchasesPanelScope.P_CAPACITY, capacity);
        return submit(PurchasesPanelScope.ON_ITEM_SIZE_CAPACITY_CHANGED);
    }

    // :: Scope accessors

    public List<Map<String, Object>> purchases() {
        var s = scope();
        if (s == null)
            return Collections.emptyList();
        return s.getList("purchases");
    }

    public int page() {
        var s = scope();
        if (s == null)
            return 0;
        var v = s.getLong("page");
        return v != null ? v.intValue() : 0;
    }

    public int pageSize() {
        var s = scope();
        if (s == null)
            return -1;
        var v = s.getLong("pageSize");
        return v != null ? v.intValue() : -1;
    }

    public int totalCount() {
        var s = scope();
        if (s == null)
            return 0;
        var v = s.getLong("totalCount");
        return v != null ? v.intValue() : 0;
    }
}
