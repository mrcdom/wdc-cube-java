package br.com.wdc.store.view.remote.shell.swt;

import java.util.ArrayList;
import java.util.Collections;

import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.home.structs.PurchaseInfo;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.PurchasesPanelViewSwt;

class PurchasesPanelViewSwtRemote extends PurchasesPanelViewSwt {
	
	public static final String CID = StoreViewContract.PurchasesPanelScope.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final StoreViewContract.EventSink sink;

	PurchasesPanelViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onOpenReceipt = this::callOnOpenReceipt;
		this.onPageChange = this::callOnPageChange;
		this.onItemSizeCapacityChanged = this::callOnItemSizeCapacityChanged;
	}

	private void callOnOpenReceipt(long id) {
		StoreViewContract.PurchasesPanelScope.onOpenReceipt(this.sink, id);
	}

	private void callOnPageChange(int pg) {
		StoreViewContract.PurchasesPanelScope.onPageChange(this.sink, pg);
	}

	private void callOnItemSizeCapacityChanged(int cap) {
		StoreViewContract.PurchasesPanelScope.onItemSizeCapacityChanged(this.sink, cap);
	}

	private HomeScope.PurchasesPanelScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new StoreViewContract.PurchasesPanelScope.State(s.values());
		var scope = new HomeScope.PurchasesPanelScope();
		var pageNum = state.page();
		scope.page.set(pageNum != null ? pageNum : 0);
		var pageSize = state.pageSize();
		scope.pageSize.set(pageSize != null ? pageSize : -1);
		var totalCount = state.totalCount();
		scope.totalCount.set(totalCount != null ? totalCount : 0);
		var rawList = state.purchases();
		if (rawList != null && !rawList.isEmpty()) {
			var purchases = new ArrayList<PurchaseInfo>(rawList.size());
			for (var raw : rawList) {
				var p = new PurchaseInfo();
				p.id = raw.id();
				p.date = raw.date();
				p.total = raw.total();
				var itemNames = raw.items();
				p.items = itemNames != null ? itemNames : Collections.emptyList();
				purchases.add(p);
			}
			scope.purchases.set(purchases);
		} else {
			scope.purchases.set(Collections.emptyList());
		}
		return scope;
	}
}
