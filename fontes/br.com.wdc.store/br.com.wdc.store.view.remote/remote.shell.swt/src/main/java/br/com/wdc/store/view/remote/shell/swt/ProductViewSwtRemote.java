package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.ProductViewSwt;

class ProductViewSwtRemote extends ProductViewSwt {
	
	public static final String CID = StoreViewContract.ProductScope.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final StoreViewContract.EventSink sink;

	ProductViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onOpenProducts = this::callOnOpenProducts;
		this.onAddToCart = this::callOnAddToCart;
		this.onChangePrice = this::callOnChangePrice;
	}

	private void callOnOpenProducts() {
		StoreViewContract.ProductScope.onOpenProducts(this.sink);
	}

	private void callOnAddToCart(int qty) {
		StoreViewContract.ProductScope.onAddToCart(this.sink, qty);
	}

	private void callOnChangePrice(String price) {
		StoreViewContract.ProductScope.onChangePrice(this.sink, price);
	}

	private ProductScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new StoreViewContract.ProductScope.State(s.values());
		var scope = new ProductScope();
		scope.error.set(WireMessages.errorOf(state.error()));
		scope.priceEditable.set(Boolean.TRUE.equals(state.priceEditable()));
		// A product is drawn even when the host sent none: one with no fields
		var raw = state.product();
		var p = new ProductInfo();
		if (raw != null) {
			p.id = raw.id();
			p.name = raw.name();
			p.description = raw.description();
			p.price = raw.price();
			p.image = raw.image();
		}
		scope.product.set(p);
		return scope;
	}
}
