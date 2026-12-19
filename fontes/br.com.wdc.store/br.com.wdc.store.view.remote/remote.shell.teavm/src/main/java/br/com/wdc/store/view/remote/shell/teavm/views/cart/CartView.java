package br.com.wdc.store.view.remote.shell.teavm.views.cart;

import java.util.ArrayList;
import java.util.List;

import org.teavm.jso.dom.html.HTMLElement;

import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.view.remote.shell.teavm.StoreViewContract;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.cart.CartSharedView;

public class CartView extends AbstractRemoteView {

    public static final String VIEW_ID = StoreViewContract.CartScope.CLASS_ID;

    private final CartSharedView shared;
    private final CartScope adaptedScope = new CartScope();

    public CartView(String vsid) {
        super(vsid);

        this.shared = new CartSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        this.shared.onBack = () -> StoreViewContract.CartScope.onOpenProducts(sink);
        this.shared.onBuy = () -> StoreViewContract.CartScope.onBuy(sink);
        // The rows are views of their own (CartItemView), referred to by id in the cart's order
        this.shared.rowElements = this::rowElements;
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private CartScope adaptScope() {
        var state = state();
        var total = state.total();
        adaptedScope.error.set(error(state.error()));
        adaptedScope.total.set(total != null ? total : 0.0);
        return adaptedScope;
    }

    private List<HTMLElement> rowElements() {
        var result = new ArrayList<HTMLElement>();
        var ids = state().rowsViewIds();
        if (ids != null) {
            for (var id : ids) {
                var element = getChildViewElement(id);
                if (element != null) {
                    result.add(element);
                }
            }
        }
        return result;
    }

    private StoreViewContract.CartScope.State state() {
        return new StoreViewContract.CartScope.State(scope().getValues());
    }
}
