package br.com.wdc.store.view.remote.shell.teavm.views.home;

import org.teavm.jso.JSBody;

import br.com.wdc.store.view.remote.shell.teavm.StoreViewContract;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.home.HomeSharedView;
import br.com.wdc.store.view.teavm.commons.views.home.HomeSharedView.HomeViewData;

public class HomeView extends AbstractRemoteView {

    public static final String VIEW_ID = StoreViewContract.HomeScope.CLASS_ID;

    private final HomeSharedView shared;
    private final HomeViewData viewData = new HomeViewData();

    public HomeView(String vsid) {
        super(vsid);

        this.shared = new HomeSharedView();
        this.shared.scopeSupplier = this::buildViewData;
        this.shared.requestUpdate = this::forceUpdate;
        this.shared.onExit = () -> StoreViewContract.HomeScope.onExit(sink);
        this.shared.onOpenCart = () -> StoreViewContract.HomeScope.onOpenCart(sink);
        this.shared.onNavigateBack = HomeView::historyBack;
        this.shared.onPurchasesPanelVisible = () -> {
            var purchasesVsid = state().purchasesPanelViewId();
            if (purchasesVsid != null && !purchasesVsid.isEmpty()) {
                // The purchases panel will re-render on next server push
            }
        };
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private HomeViewData buildViewData() {
        var state = state();
        var nickName = state.nickName();
        var cartItemCount = state.cartItemCount();
        viewData.nickName = nickName != null ? nickName : "";
        viewData.cartCount = String.valueOf(cartItemCount != null ? cartItemCount : 0);
        var error = error(state.error());
        viewData.errorMessage = error != null ? error.message() : null;

        viewData.productsPanelEl = getChildViewElement(state.productsPanelViewId());
        viewData.purchasesPanelEl = getChildViewElement(state.purchasesPanelViewId());
        viewData.contentViewEl = getChildViewElement(state.contentViewId());
        return viewData;
    }

    private StoreViewContract.HomeScope.State state() {
        return new StoreViewContract.HomeScope.State(scope().getValues());
    }

    @JSBody(params = {}, script = "history.back();")
    private static native void historyBack();
}
