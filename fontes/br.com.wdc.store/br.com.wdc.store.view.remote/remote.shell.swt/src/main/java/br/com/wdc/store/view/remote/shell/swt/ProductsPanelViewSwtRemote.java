package br.com.wdc.store.view.remote.shell.swt;

import java.util.ArrayList;
import java.util.Collections;

import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.products.structs.ProductInfo;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.restricted.home.HomeScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.ProductsPanelViewSwt;

class ProductsPanelViewSwtRemote extends ProductsPanelViewSwt {
	
	public static final String CID = HomeScopeContract.ProductsPanelEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final ViewContract.EventSink sink;
	final HomeScopeContract.ProductsPanelEmitter send;

	ProductsPanelViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.send = new HomeScopeContract.ProductsPanelEmitter(this.sink);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onOpenProduct = this::callOnOpenProduct;
	}

	private void callOnOpenProduct(long id) {
		this.send.onOpenProduct(id);
	}

	private HomeScope.ProductsPanelScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new HomeScopeContract.ProductsPanelState(s.values());
		var scope = new HomeScope.ProductsPanelScope();
		var rawList = state.products();
		if (rawList != null && !rawList.isEmpty()) {
			var products = new ArrayList<ProductInfo>(rawList.size());
			for (var raw : rawList) {
				var p = new ProductInfo();
				p.id = raw.id();
				p.name = raw.name();
				p.price = raw.price();
				p.image = raw.image();
				products.add(p);
			}
			scope.products.set(products);
		} else {
			scope.products.set(Collections.emptyList());
		}
		return scope;
	}
}
