package br.com.wdc.store.view.remote.shell.teavm.views.product;

import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;
import br.com.wdc.store.view.remote.shell.teavm.StoreViewContract;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.product.ProductSharedView;

public class ProductView extends AbstractRemoteView {

    public static final String VIEW_ID = StoreViewContract.ProductScope.CLASS_ID;

    private final ProductSharedView shared;
    private final ProductScope adaptedScope = new ProductScope();
    private final ProductInfo adaptedProduct = new ProductInfo();

    public ProductView(String vsid) {
        super(vsid);

        this.shared = new ProductSharedView();
        this.shared.scopeSupplier = this::adaptScope;
        this.shared.requestUpdate = this::forceUpdate;
        this.shared.onBack = () -> StoreViewContract.ProductScope.onOpenProducts(sink);
        this.shared.onAddToCart = qty -> StoreViewContract.ProductScope.onAddToCart(sink, qty);
        this.shared.onChangePrice = price -> StoreViewContract.ProductScope.onChangePrice(sink, price);
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private ProductScope adaptScope() {
        var state = new StoreViewContract.ProductScope.State(scope().getValues());
        adaptedScope.error.set(error(state.error()));
        adaptedScope.product.set(adaptProduct(state.product()));
        adaptedScope.priceEditable.set(Boolean.TRUE.equals(state.priceEditable()));
        return adaptedScope;
    }

    private ProductInfo adaptProduct(StoreViewContract.Structs.ProductInfo wire) {
        if (wire == null) {
            adaptedProduct.id = -1;
            adaptedProduct.name = "";
            adaptedProduct.image = "";
            adaptedProduct.price = 0;
            adaptedProduct.description = "";
            return adaptedProduct;
        }
        adaptedProduct.id = wire.id();
        adaptedProduct.name = orEmpty(wire.name());
        adaptedProduct.image = orEmpty(wire.image());
        adaptedProduct.price = wire.price();
        adaptedProduct.description = orEmpty(wire.description());
        return adaptedProduct;
    }

    private static String orEmpty(String text) {
        return text != null ? text : "";
    }
}
