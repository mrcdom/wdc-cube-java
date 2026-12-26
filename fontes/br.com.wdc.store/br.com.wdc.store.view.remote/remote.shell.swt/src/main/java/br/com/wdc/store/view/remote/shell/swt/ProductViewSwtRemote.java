package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.restricted.products.ProductScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.ProductViewSwt;

class ProductViewSwtRemote extends ProductViewSwt {
	
	public static final String CID = ProductScopeContract.ProductEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final ViewContract.EventSink sink;
	final ProductScopeContract.ProductEmitter send;

	ProductViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.send = new ProductScopeContract.ProductEmitter(this.sink);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onOpenProducts = this::callOnOpenProducts;
		this.onAddToCart = this::callOnAddToCart;
		this.onChangePrice = this::callOnChangePrice;
		this.onChangeImage = this.send::onChangeImage;
	}

	private void callOnOpenProducts() {
		this.send.onOpenProducts();
	}

	private void callOnAddToCart(int qty) {
		this.send.onAddToCart(qty);
	}

	private void callOnChangePrice(String price) {
		this.send.onChangePrice(price);
	}

	private ProductScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new ProductScopeContract.ProductState(s.values());
		var scope = new ProductScope();
		scope.error.set(WireMessages.errorOf(state.error()));
		scope.priceEditable.set(Boolean.TRUE.equals(state.priceEditable()));
		scope.imageEditable.set(Boolean.TRUE.equals(state.imageEditable()));
		scope.imageProgress.set(WireMessages.messageOf(state.imageProgress()));
		scope.imageVersion.set(state.imageVersion() != null ? state.imageVersion() : 0);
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
