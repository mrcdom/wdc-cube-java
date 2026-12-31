package br.com.wdc.store.view.remote.shell.swt;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;

import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.home.structs.PurchaseInfo;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.restricted.home.HomeScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.PurchasesPanelViewSwt;

class PurchasesPanelViewSwtRemote extends PurchasesPanelViewSwt {
	
	public static final String CID = HomeScopeContract.PurchasesPanelEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final ViewContract.EventSink sink;
	final HomeScopeContract.PurchasesPanelEmitter send;

	PurchasesPanelViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.send = new HomeScopeContract.PurchasesPanelEmitter(this.sink);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onOpenReceipt = this::callOnOpenReceipt;
		this.onPageChange = this::callOnPageChange;
		this.onItemSizeCapacityChanged = this::callOnItemSizeCapacityChanged;
	}

	private void callOnOpenReceipt(long id) {
		this.send.onOpenReceipt(id);
	}

	private void callOnPageChange(int pg) {
		this.send.onPageChange(pg);
	}

	private void callOnItemSizeCapacityChanged(int cap) {
		this.send.onItemSizeCapacityChanged(cap);
	}

	private HomeScope.PurchasesPanelScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new HomeScopeContract.PurchasesPanelState(s.values());
		var scope = new HomeScope.PurchasesPanelScope();
		var pageNum = state.page();
		scope.page.set(pageNum != null ? pageNum : 1);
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
				p.date = raw.date() != null ? LocalDate.parse(raw.date()) : null;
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
