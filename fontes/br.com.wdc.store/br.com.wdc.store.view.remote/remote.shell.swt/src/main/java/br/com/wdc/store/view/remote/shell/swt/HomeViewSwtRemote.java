package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.HomeViewSwt;

class HomeViewSwtRemote extends HomeViewSwt {
	
	public static final String CID = StoreViewContract.HomeScope.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final StoreViewContract.EventSink sink;

	HomeViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onExit = this::callOnExit;
		this.onOpenCart = this::callOnOpenCart;
	}

	private void callOnExit() {
		StoreViewContract.HomeScope.onExit(this.sink);
	}

	private void callOnOpenCart() {
		StoreViewContract.HomeScope.onOpenCart(this.sink);
	}

	private HomeScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new StoreViewContract.HomeScope.State(s.values());
		var scope = new HomeScope();
		var contentId = state.contentViewId();
		if (contentId != null) {
			scope.content.set(this.ctx.drawnBy(new Scope() {
			}, contentId));
		}
		// The panels are segments drawn by views of their own: the host refers to each by the id of its view
		var productsPanelId = state.productsPanelViewId();
		if (productsPanelId != null) {
			scope.productsPanel.set(this.ctx.drawnBy(new HomeScope.ProductsPanelScope(), productsPanelId));
		}
		var purchasesPanelId = state.purchasesPanelViewId();
		if (purchasesPanelId != null) {
			scope.purchasesPanel.set(this.ctx.drawnBy(new HomeScope.PurchasesPanelScope(), purchasesPanelId));
		}
		scope.nickName.set(state.nickName());
		var cartCount = state.cartItemCount();
		scope.cartItemCount.set(cartCount != null ? cartCount : 0);
		scope.error.set(WireMessages.errorOf(state.error()));
		return scope;
	}
}
