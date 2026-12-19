package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.ProductsPanelScope;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.Structs;

/**
 * Client mirror of {@code ProductsPanelPresenter} (classId {@value ProductsPanelScope#CLASS_ID}).
 * <p>
 * Events: {@link ProductsPanelScope}.
 */
public class ProductsPanelPresenterClient extends StorePresenterClient {

    public static Optional<ProductsPanelPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(ProductsPanelScope.CLASS_ID, ProductsPanelPresenterClient.class);
    }

    public static List<ProductsPanelPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(ProductsPanelScope.CLASS_ID, ProductsPanelPresenterClient.class);
    }

    public ProductsPanelPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code ProductsPanelPresenter.onOpenProduct(productId)}. */
    public HostResponse onOpenProduct(long productId) throws InterruptedException, TimeoutException {
        return send(sink -> ProductsPanelScope.onOpenProduct(sink, productId));
    }

    // :: Scope accessors

    public List<Structs.ProductInfo> products() {
        var products = new ProductsPanelScope.State(values()).products();
        return products != null ? products : Collections.emptyList();
    }
}
