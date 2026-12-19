package br.com.wdc.store.view.remote.shell.teavm.views.home;

import java.util.ArrayList;
import java.util.List;

import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.home.structs.PurchaseInfo;
import br.com.wdc.store.view.remote.shell.teavm.StoreViewContract;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.home.PurchasesPanelSharedView;

public class PurchasesPanelView extends AbstractRemoteView {

    public static final String VIEW_ID = StoreViewContract.PurchasesPanelScope.CLASS_ID;

    private final PurchasesPanelSharedView shared;
    private final HomeScope.PurchasesPanelScope adaptedScope = new HomeScope.PurchasesPanelScope();

    public PurchasesPanelView(String vsid) {
        super(vsid);

        this.shared = new PurchasesPanelSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        this.shared.requestUpdate = this::forceUpdate;
        this.shared.onOpenReceipt = id -> StoreViewContract.PurchasesPanelScope.onOpenReceipt(sink, id);
        this.shared.onPageChange = page -> StoreViewContract.PurchasesPanelScope.onPageChange(sink, page);
        this.shared.onPageSizeChanged = capacity -> StoreViewContract.PurchasesPanelScope
                .onItemSizeCapacityChanged(sink, capacity);
    }

    @Override
    public void doUpdate() {
        super.doUpdate();
        shared.afterUpdate();
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private HomeScope.PurchasesPanelScope adaptScope() {
        var state = new StoreViewContract.PurchasesPanelScope.State(scope().getValues());
        adaptedScope.purchases.set(purchases(state.purchases()));
        adaptedScope.page.set(orZero(state.page()));
        adaptedScope.pageSize.set(orZero(state.pageSize()));
        adaptedScope.totalCount.set(orZero(state.totalCount()));
        return adaptedScope;
    }

    private static List<PurchaseInfo> purchases(List<StoreViewContract.Structs.PurchaseInfo> wire) {
        if (wire == null) {
            return List.of();
        }
        var result = new ArrayList<PurchaseInfo>();
        for (var item : wire) {
            result.add(purchaseInfo(item));
        }
        return result;
    }

    private static PurchaseInfo purchaseInfo(StoreViewContract.Structs.PurchaseInfo wire) {
        var info = new PurchaseInfo();
        info.id = wire.id();
        info.date = wire.date();
        info.total = wire.total();
        var items = wire.items();
        info.items = items != null ? items : List.of();
        return info;
    }

    private static int orZero(Integer value) {
        return value != null ? value : 0;
    }
}
