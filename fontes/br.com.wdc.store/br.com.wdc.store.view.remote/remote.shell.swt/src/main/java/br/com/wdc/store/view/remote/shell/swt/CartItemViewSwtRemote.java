package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.restricted.cart.CartScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.CartItemViewSwt;

/** A row of the cart: a view of its own, whose actions are the row's (no product id goes back). */
class CartItemViewSwtRemote extends CartItemViewSwt {

	public static final String CID = CartScopeContract.CartItemEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final ViewContract.EventSink sink;
	final CartScopeContract.CartItemEmitter send;

	CartItemViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.send = new CartScopeContract.CartItemEmitter(this.sink);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onRemove = this.send::onRemove;
		this.onModifyQuantity = this.send::onModifyQuantity;
	}

	private CartScope.CartItemScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new CartScopeContract.CartItemState(s.values());
		var row = new CartScope.CartItemScope();
		row.name.set(state.name());
		var price = state.price();
		row.price.set(price != null ? price : 0.0);
		var quantity = state.quantity();
		row.quantity.set(quantity != null ? quantity : 0);
		return row;
	}
}
