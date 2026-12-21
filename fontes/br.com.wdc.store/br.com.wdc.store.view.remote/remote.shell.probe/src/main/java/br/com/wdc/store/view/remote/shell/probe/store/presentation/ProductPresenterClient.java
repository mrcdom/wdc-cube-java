package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.products.ProductScopeContract;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.products.structs.ProductInfoContract;

/**
 * Client mirror of {@code ProductPresenter} (classId {@value ProductScopeContract.ProductEmitter#CLASS_ID}).
 * <p>
 * Events: {@link ProductScopeContract.ProductEmitter}.
 */
public class ProductPresenterClient extends StorePresenterClient {

    public static Optional<ProductPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(ProductScopeContract.ProductEmitter.CLASS_ID, ProductPresenterClient.class);
    }

    public static List<ProductPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(ProductScopeContract.ProductEmitter.CLASS_ID, ProductPresenterClient.class);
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
        return send(sink -> new ProductScopeContract.ProductEmitter(sink).onOpenProducts());
    }

    /** Triggers {@code ProductPresenter.onAddToCart(quantity)}. */
    public HostResponse onAddToCart(int quantity) throws InterruptedException, TimeoutException {
        return send(sink -> new ProductScopeContract.ProductEmitter(sink).onAddToCart(quantity));
    }

    /**
     * Triggers {@code ProductPresenter.onChangePrice(price)}, with the price as the user typed it: a valid price is
     * asked first, changes only on the confirmation's yes ({@link ConfirmPresenterClient#onYes()}), and its change shows
     * a SUCCESS alert ({@link AlertPresenterClient#onClose()}).
     */
    public HostResponse onChangePrice(String price) throws InterruptedException, TimeoutException {
        return send(sink -> new ProductScopeContract.ProductEmitter(sink).onChangePrice(price));
    }

    // :: Scope accessors

    /** The current product ({@code id}, {@code name}, {@code description}, etc.), or {@code null} when there is none. */
    public ProductInfoContract product() {
        return new ProductScopeContract.ProductState(values()).product();
    }

    public Long productId() {
        var p = product();
        return p != null ? p.id() : null;
    }

    public String productName() {
        var p = product();
        return p != null ? String.valueOf(p.name()) : null;
    }
}
