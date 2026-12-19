package br.com.wdc.store.view.remote.shell.teavm.views.home;

import org.teavm.jso.JSBody;

import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.remote.shell.teavm.contract.presenter.restricted.home.HomeScopeContract;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.home.HomeSharedView.HomeViewData;
import br.com.wdc.store.view.teavm.commons.views.home.HomeSharedView;

public class HomeView extends AbstractRemoteView {

    public static final String VIEW_ID = HomeScopeContract.HomeEmitter.CLASS_ID;

    private final HomeScopeContract.HomeEmitter send = new HomeScopeContract.HomeEmitter(sink);

    private final HomeSharedView shared;
    private final HomeViewData viewData = new HomeViewData();

    public HomeView(String vsid) {
        super(vsid);

        this.shared = new HomeSharedView();
        this.shared.scopeSupplier = this::buildViewData;
        this.shared.requestUpdate = this::forceUpdate;
        this.shared.onExit = send::onExit;
        this.shared.onOpenCart = send::onOpenCart;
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

    private HomeScopeContract.HomeState state() {
        return new HomeScopeContract.HomeState(scope().getValues());
    }

    @JSBody(params = {}, script = "history.back();")
    private static native void historyBack();
}
