package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.ProductsPanelScope;

/**
 * Client mirror of {@code ProductsPanelPresenter} (classId {@value ProductsPanelScope#CLASS_ID}).
 * <p>
 * Events: {@link ProductsPanelScope}.
 */
public class ProductsPanelPresenterClient extends AbstractPresenterClient {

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
        field(ProductsPanelScope.P_PRODUCT_ID, productId);
        return submit(ProductsPanelScope.ON_OPEN_PRODUCT);
    }

    // :: Scope accessors

    public List<Map<String, Object>> products() {
        var s = scope();
        if (s == null)
            return Collections.emptyList();
        return s.getList("products");
    }
}
