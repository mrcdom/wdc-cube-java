package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.ReceiptScope;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.Structs;

/**
 * Client mirror of {@code ReceiptPresenter} (classId {@value ReceiptScope#CLASS_ID}).
 * <p>
 * Events: {@link ReceiptScope}.
 */
public class ReceiptPresenterClient extends StorePresenterClient {

    public static Optional<ReceiptPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(ReceiptScope.CLASS_ID, ReceiptPresenterClient.class);
    }

    public static List<ReceiptPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(ReceiptScope.CLASS_ID, ReceiptPresenterClient.class);
    }

    public ReceiptPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code ReceiptPresenter.onOpenProducts()}. */
    public HostResponse onOpenProducts() throws InterruptedException, TimeoutException {
        return send(sink -> ReceiptScope.onOpenProducts(sink));
    }

    // :: Scope accessors

    public boolean notifySuccess() {
        return Boolean.TRUE.equals(state().notifySuccess());
    }

    /** The receipt ({@code purchaseId}, {@code items}, {@code total}, etc.), or {@code null} when there is none. */
    public Structs.ReceiptForm receipt() {
        return state().receipt();
    }

    private ReceiptScope.State state() {
        return new ReceiptScope.State(values());
    }
}
