package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.receipt.ReceiptScopeContract;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.receipt.structs.ReceiptFormContract;

/**
 * Client mirror of {@code ReceiptPresenter} (classId {@value ReceiptScopeContract.ReceiptEmitter#CLASS_ID}).
 * <p>
 * Events: {@link ReceiptScopeContract.ReceiptEmitter}.
 */
public class ReceiptPresenterClient extends StorePresenterClient {

    public static Optional<ReceiptPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(ReceiptScopeContract.ReceiptEmitter.CLASS_ID, ReceiptPresenterClient.class);
    }

    public static List<ReceiptPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(ReceiptScopeContract.ReceiptEmitter.CLASS_ID, ReceiptPresenterClient.class);
    }

    public ReceiptPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code ReceiptPresenter.onOpenProducts()}. */
    public HostResponse onOpenProducts() throws InterruptedException, TimeoutException {
        return send(sink -> new ReceiptScopeContract.ReceiptEmitter(sink).onOpenProducts());
    }

    // :: Scope accessors

    public boolean notifySuccess() {
        return Boolean.TRUE.equals(state().notifySuccess());
    }

    /** The receipt ({@code purchaseId}, {@code items}, {@code total}, etc.), or {@code null} when there is none. */
    public ReceiptFormContract receipt() {
        return state().receipt();
    }

    private ReceiptScopeContract.ReceiptState state() {
        return new ReceiptScopeContract.ReceiptState(values());
    }
}
