package br.com.wdc.store.view.remote.shell.teavm.views.cart;

import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.view.remote.shell.teavm.StoreViewContract;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.cart.CartItemSharedView;

/** A row of the cart: a view of its own, whose actions are the row's (no product id goes back). */
public class CartItemView extends AbstractRemoteView {

    public static final String VIEW_ID = StoreViewContract.CartItemScope.CLASS_ID;

    private final CartItemSharedView shared;
    private final CartScope.CartItemScope adaptedScope = new CartScope.CartItemScope();

    public CartItemView(String vsid) {
        super(vsid);

        this.shared = new CartItemSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        this.shared.onModifyQuantity = qty -> StoreViewContract.CartItemScope.onModifyQuantity(sink, qty);
        this.shared.onRemove = () -> StoreViewContract.CartItemScope.onRemove(sink);
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private CartScope.CartItemScope adaptScope() {
        var state = new StoreViewContract.CartItemScope.State(scope().getValues());
        var price = state.price();
        var quantity = state.quantity();
        adaptedScope.name.set(state.name());
        adaptedScope.price.set(price != null ? price : 0.0);
        adaptedScope.quantity.set(quantity != null ? quantity : 0);
        return adaptedScope;
    }
}
