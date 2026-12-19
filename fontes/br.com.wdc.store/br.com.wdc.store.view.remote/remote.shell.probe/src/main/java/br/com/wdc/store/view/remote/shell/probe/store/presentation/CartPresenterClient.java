package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.cart.CartScopeContract;

/**
 * Client mirror of {@code CartPresenter} (classId {@value CartScopeContract.CartEmitter#CLASS_ID}).
 * <p>
 * Events: {@link CartScopeContract.CartEmitter}. The rows are views of their own ({@link CartItemPresenterClient}), referred to by
 * {@code rowsViewIds}.
 */
public class CartPresenterClient extends StorePresenterClient {

    public static Optional<CartPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(CartScopeContract.CartEmitter.CLASS_ID, CartPresenterClient.class);
    }

    public static List<CartPresenterClient> getAll(HostClient client) {
        return client.presentersByClass(CartScopeContract.CartEmitter.CLASS_ID, CartPresenterClient.class);
    }

    public CartPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Triggers {@code CartPresenter.onBuy()}. */
    public HostResponse onBuy() throws InterruptedException, TimeoutException {
        return send(sink -> new CartScopeContract.CartEmitter(sink).onBuy());
    }

    /** Triggers {@code CartPresenter.onOpenProducts()}. */
    public HostResponse onOpenProducts() throws InterruptedException, TimeoutException {
        return send(sink -> new CartScopeContract.CartEmitter(sink).onOpenProducts());
    }

    // :: Scope accessors

    /** The rows, in the cart's order: each one a view of its own. */
    public List<CartItemPresenterClient> rows() {
        var ids = state().rowsViewIds();
        if (ids == null) {
            return Collections.emptyList();
        }
        var rows = new ArrayList<CartItemPresenterClient>(ids.size());
        for (var id : ids) {
            rows.add(client.presenterByInstanceId(id, CartItemPresenterClient.class));
        }
        return rows;
    }

    public int itemCount() {
        return rows().size();
    }

    public double total() {
        var v = state().total();
        return v != null ? v : 0.0;
    }

    private CartScopeContract.CartState state() {
        return new CartScopeContract.CartState(values());
    }
}
