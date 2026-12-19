package br.com.wdc.store.view.remote.shell.swt;

import java.util.ArrayList;

import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptScope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptItem;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.ReceiptViewSwt;

class ReceiptViewSwtRemote extends ReceiptViewSwt {
	
	public static final String CID = StoreViewContract.ReceiptScope.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final StoreViewContract.EventSink sink;

	ReceiptViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onOpenProducts = this::callOnOpenProducts;
	}

	private void callOnOpenProducts() {
		StoreViewContract.ReceiptScope.onOpenProducts(this.sink);
	}

	private ReceiptScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new StoreViewContract.ReceiptScope.State(s.values());
		var scope = new ReceiptScope();
		scope.notifySuccess.set(Boolean.TRUE.equals(state.notifySuccess()));
		// A receipt is drawn even when the host sent none: its date and total read as zero
		var raw = state.receipt();
		var date = raw != null ? raw.date() : null;
		var total = raw != null ? raw.total() : null;
		var rawItems = raw != null ? raw.items() : null;
		var form = new ReceiptForm();
		form.date = date != null ? date : 0L;
		form.total = total != null ? total : 0.0;
		if (rawItems != null) {
			var items = new ArrayList<ReceiptItem>(rawItems.size());
			for (var ri : rawItems) {
				var item = new ReceiptItem();
				item.description = ri.description();
				item.value = ri.value();
				item.quantity = ri.quantity();
				items.add(item);
			}
			form.items = items;
		}
		scope.receipt.set(form);
		return scope;
	}
}
