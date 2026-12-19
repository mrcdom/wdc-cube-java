package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.home.HomeScopeContract.ProductsPanelEmitter;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.home.HomeScopeContract.ProductsPanelState;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.products.structs.ProductInfoContract;

/**
 * Client mirror of {@code ProductsPanelPresenter} (classId {@value ProductsPanelEmitter#CLASS_ID}).
 * <p>
 * Events: {@link ProductsPanelEmitter}.
 */
public class ProductsPanelPresenterClient extends StorePresenterClient {

    public static Optional<ProductsPanelPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(ProductsPanelEmitter.CLASS_ID, ProductsPanelPresenterClient.class);
    }

    public static List<ProductsPanelPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(ProductsPanelEmitter.CLASS_ID, ProductsPanelPresenterClient.class);
    }

    public ProductsPanelPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code ProductsPanelPresenter.onOpenProduct(productId)}. */
    public HostResponse onOpenProduct(long productId) throws InterruptedException, TimeoutException {
        return send(sink -> new ProductsPanelEmitter(sink).onOpenProduct(productId));
    }

    // :: Scope accessors

    public List<ProductInfoContract> products() {
        var products = new ProductsPanelState(values()).products();
        return products != null ? products : Collections.emptyList();
    }
}
