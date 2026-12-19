package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.ProductScope;

/**
 * Client mirror of {@code ProductPresenter} (classId {@value ProductScope#CLASS_ID}).
 * <p>
 * Events: {@link ProductScope}.
 */
public class ProductPresenterClient extends AbstractPresenterClient {

    public static Optional<ProductPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(ProductScope.CLASS_ID, ProductPresenterClient.class);
    }

    public static List<ProductPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(ProductScope.CLASS_ID, ProductPresenterClient.class);
    }

    public ProductPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    public ProductPresenterClient(String instanceId, HostClient client) {
        super(instanceId, client);
    }

    // :: Events

    /** Triggers {@code ProductPresenter.onOpenProducts()}. */
    public HostResponse onOpenProducts() throws InterruptedException, TimeoutException {
        return submit(ProductScope.ON_OPEN_PRODUCTS);
    }

    /** Triggers {@code ProductPresenter.onAddToCart(quantity)}. */
    public HostResponse onAddToCart(int quantity) throws InterruptedException, TimeoutException {
        field(ProductScope.P_QUANTITY, quantity);
        return submit(ProductScope.ON_ADD_TO_CART);
    }

    /** Triggers {@code ProductPresenter.onChangePrice(price)}, with the price as the user typed it. */
    public HostResponse onChangePrice(String price) throws InterruptedException, TimeoutException {
        field(ProductScope.P_PRICE, price);
        return submit(ProductScope.ON_CHANGE_PRICE);
    }

    // :: Scope accessors

    /** The current product map ({@code id}, {@code name}, {@code description}, etc.). */
    public Map<String, Object> product() {
        var s = scope();
        if (s == null)
            return null;
        var v = s.values().get("product");
        if (v instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked")
            var typed = (Map<String, Object>) m;
            return typed;
        }
        return null;
    }

    public Long productId() {
        var p = product();
        if (p == null)
            return null;
        var v = p.get("id");
        return v instanceof Number n ? n.longValue() : null;
    }

    public String productName() {
        var p = product();
        return p != null ? String.valueOf(p.get("name")) : null;
    }
}
