package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.CartItemScope;

/**
 * Client mirror of a cart row ({@code CartScope.CartItemScope}, classId {@value CartItemScope#CLASS_ID}): a view of
 * its own, whose actions are the row's — no product id goes back.
 * <p>
 * Events: {@link CartItemScope}.
 */
public class CartItemPresenterClient extends StorePresenterClient {

    public CartItemPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    public HostResponse onRemove() throws InterruptedException, TimeoutException {
        return send(sink -> CartItemScope.onRemove(sink));
    }

    public HostResponse onModifyQuantity(int quantity) throws InterruptedException, TimeoutException {
        return send(sink -> CartItemScope.onModifyQuantity(sink, quantity));
    }

    // :: Scope accessors

    public long id() {
        var v = state().id();
        return v != null ? v : -1L;
    }

    public long quantity() {
        var v = state().quantity();
        return v != null ? v : 0L;
    }

    private CartItemScope.State state() {
        return new CartItemScope.State(values());
    }
}
