package br.com.wdc.store.view.remote.shell.teavm.views.product;

import java.util.Map;

import br.com.wdc.framework.commons.lang.CoerceUtils;
import br.com.wdc.framework.cube.remote.bridge.teavm.ViewScope;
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
        this.shared.onBack = () -> submit(StoreViewContract.ProductScope.ON_OPEN_PRODUCTS);
        this.shared.onAddToCart = qty -> {
            setFormField(StoreViewContract.ProductScope.P_QUANTITY, qty);
            submit(StoreViewContract.ProductScope.ON_ADD_TO_CART);
        };
        this.shared.onChangePrice = price -> {
            setFormField(StoreViewContract.ProductScope.P_PRICE, price);
            submit(StoreViewContract.ProductScope.ON_CHANGE_PRICE);
        };
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private ProductScope adaptScope() {
        ViewScope scope = scope();
        adaptedScope.error.set(getError("error"));
        adaptedScope.product.set(adaptProduct(scope));
        adaptedScope.priceEditable.set(scope.getBoolean("priceEditable"));
        return adaptedScope;
    }

    private ProductInfo adaptProduct(ViewScope scope) {
        Map<String, Object> map = scope.getMap("product");
        if (map.isEmpty()) {
            adaptedProduct.id = -1;
            adaptedProduct.name = "";
            adaptedProduct.image = "";
            adaptedProduct.price = 0;
            adaptedProduct.description = "";
            return adaptedProduct;
        }
        adaptedProduct.id = CoerceUtils.asLong(map.get("id"));
        adaptedProduct.name = CoerceUtils.asString(map.get("name"), "");
        var rawImage = CoerceUtils.asString(map.get("image"));
        adaptedProduct.image = rawImage != null ? rawImage : "";
        var priceVal = CoerceUtils.asNumber(map.get("price"));
        adaptedProduct.price = priceVal != null ? priceVal.doubleValue() : 0;
        adaptedProduct.description = CoerceUtils.asString(map.get("description"), "");
        return adaptedProduct;
    }
}
