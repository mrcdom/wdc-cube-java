package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.StoreViewContract.CartItemScope;

/**
 * Client mirror of a cart row ({@code CartScope.CartItemScope}, classId {@value CartItemScope#CLASS_ID}): a view of
 * its own, whose actions are the row's — no product id goes back.
 * <p>
 * Events: {@link CartItemScope}.
 */
public class CartItemPresenterClient extends AbstractPresenterClient {

    public CartItemPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    public HostResponse onRemove() throws InterruptedException, TimeoutException {
        return submit(CartItemScope.ON_REMOVE);
    }

    public HostResponse onModifyQuantity(int quantity) throws InterruptedException, TimeoutException {
        field(CartItemScope.P_QUANTITY, quantity);
        return submit(CartItemScope.ON_MODIFY_QUANTITY);
    }

    // :: Scope accessors

    public long id() {
        var s = scope();
        var v = s != null ? s.getLong("id") : null;
        return v != null ? v : -1L;
    }

    public long quantity() {
        var s = scope();
        var v = s != null ? s.getLong("quantity") : null;
        return v != null ? v : 0L;
    }
}
