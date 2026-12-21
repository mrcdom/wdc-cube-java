package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.cart.CartScopeContract.CartItemEmitter;
import br.com.wdc.store.view.remote.shell.probe.store.contract.presenter.restricted.cart.CartScopeContract.CartItemState;

/**
 * Client mirror of a cart row ({@code CartScope.CartItemScope}, classId {@value CartItemEmitter#CLASS_ID}): a view of
 * its own, whose actions are the row's — no product id goes back.
 * <p>
 * Events: {@link CartItemEmitter}.
 */
public class CartItemPresenterClient extends StorePresenterClient {

    public CartItemPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Asks to remove the row: the item leaves only on the confirmation's yes ({@link ConfirmPresenterClient#onYes()}). */
    public HostResponse onRemove() throws InterruptedException, TimeoutException {
        return send(sink -> new CartItemEmitter(sink).onRemove());
    }

    public HostResponse onModifyQuantity(int quantity) throws InterruptedException, TimeoutException {
        return send(sink -> new CartItemEmitter(sink).onModifyQuantity(quantity));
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

    private CartItemState state() {
        return new CartItemState(values());
    }
}
