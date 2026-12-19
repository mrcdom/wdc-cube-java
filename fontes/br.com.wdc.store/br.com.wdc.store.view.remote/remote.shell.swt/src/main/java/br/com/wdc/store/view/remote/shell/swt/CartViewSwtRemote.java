package br.com.wdc.store.view.remote.shell.swt;

import java.util.ArrayList;
import java.util.List;

import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.restricted.cart.CartScopeContract;
import br.com.wdc.store.view.swt.AbstractViewSwt;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.CartViewSwt;

class CartViewSwtRemote extends CartViewSwt {
	
	public static final String CID = CartScopeContract.CartEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final ViewContract.EventSink sink;
	final CartScopeContract.CartEmitter send;

	CartViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.send = new CartScopeContract.CartEmitter(this.sink);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onBuy = this::callOnBuy;
		this.onOpenProducts = this::callOnOpenProducts;
		// The rows are views of their own (CartItemViewSwtRemote), referred to by id in the cart's order
		this.rowViews = this::rowViewsImpl;
	}

	private void callOnBuy() {
		this.send.onBuy();
	}

	private void callOnOpenProducts() {
		this.send.onOpenProducts();
	}

	private CartScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new CartScopeContract.CartState(s.values());
		var scope = new CartScope();
		scope.error.set(WireMessages.errorOf(state.error()));
		var total = state.total();
		scope.total.set(total != null ? total : 0.0);
		return scope;
	}

	private List<AbstractViewSwt> rowViewsImpl() {
		var s = this.ctx.scope(this.vsid);
		var result = new ArrayList<AbstractViewSwt>();
		var ids = s != null ? new CartScopeContract.CartState(s.values()).rowsViewIds() : null;
		if (ids != null) {
			for (var id : ids) {
				var row = this.ctx.viewLookup(id);
				if (row != null) {
					result.add(row);
				}
			}
		}
		return result;
	}
}
