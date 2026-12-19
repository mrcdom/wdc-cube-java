package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.CartItemViewSwt;

/** A row of the cart: a view of its own, whose actions are the row's (no product id goes back). */
class CartItemViewSwtRemote extends CartItemViewSwt {

	public static final String CID = StoreViewContract.CartItemScope.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final StoreViewContract.EventSink sink;

	CartItemViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onRemove = () -> StoreViewContract.CartItemScope.onRemove(this.sink);
		this.onModifyQuantity = qty -> StoreViewContract.CartItemScope.onModifyQuantity(this.sink, qty);
	}

	private CartScope.CartItemScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new StoreViewContract.CartItemScope.State(s.values());
		var row = new CartScope.CartItemScope();
		row.name.set(state.name());
		var price = state.price();
		row.price.set(price != null ? price : 0.0);
		var quantity = state.quantity();
		row.quantity.set(quantity != null ? quantity : 0);
		return row;
	}
}
