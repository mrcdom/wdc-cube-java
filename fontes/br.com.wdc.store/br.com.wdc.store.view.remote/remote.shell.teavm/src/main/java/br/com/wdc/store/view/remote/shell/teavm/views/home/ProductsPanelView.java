package br.com.wdc.store.view.remote.shell.teavm.views.home;

import java.util.ArrayList;
import java.util.List;

import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.remote.shell.teavm.contract.presenter.restricted.home.HomeScopeContract;
import br.com.wdc.store.view.remote.shell.teavm.contract.presenter.restricted.products.structs.ProductInfoContract;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.home.ProductsPanelSharedView;

public class ProductsPanelView extends AbstractRemoteView {

    public static final String VIEW_ID = HomeScopeContract.ProductsPanelEmitter.CLASS_ID;

    private final HomeScopeContract.ProductsPanelEmitter send = new HomeScopeContract.ProductsPanelEmitter(sink);

    private final ProductsPanelSharedView shared;
    private final HomeScope.ProductsPanelScope adaptedScope = new HomeScope.ProductsPanelScope();

    public ProductsPanelView(String vsid) {
        super(vsid);

        this.shared = new ProductsPanelSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        this.shared.onOpenProduct = send::onOpenProduct;
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private HomeScope.ProductsPanelScope adaptScope() {
        var state = new HomeScopeContract.ProductsPanelState(scope().getValues());
        adaptedScope.products.set(products(state.products()));
        return adaptedScope;
    }

    private static List<ProductInfo> products(List<ProductInfoContract> wire) {
        if (wire == null) {
            return List.of();
        }
        var result = new ArrayList<ProductInfo>();
        for (var item : wire) {
            result.add(productInfo(item));
        }
        return result;
    }

    private static ProductInfo productInfo(ProductInfoContract wire) {
        var info = new ProductInfo();
        info.id = wire.id();
        info.name = orEmpty(wire.name());
        info.image = orEmpty(wire.image());
        info.price = wire.price();
        info.description = orEmpty(wire.description());
        return info;
    }

    private static String orEmpty(String text) {
        return text != null ? text : "";
    }
}
