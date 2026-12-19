package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.store.presentation.presenter.open.login.LoginScope;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.LoginViewSwt;

class LoginViewSwtRemote extends LoginViewSwt {

	public static final String CID = StoreViewContract.LoginScope.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final StoreViewContract.EventSink sink;

	LoginViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onEnter = this::callOnEnter;
	}

	/** The password goes out ciphered with the key of the connection. */
	private void callOnEnter(String user, String pass) {
		StoreViewContract.LoginScope.onEnter(this.sink, user, pass);
	}

	private LoginScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new StoreViewContract.LoginScope.State(s.values());
		var scope = new LoginScope();
		scope.userName.set(state.userName());
		scope.error.set(WireMessages.errorOf(state.error()));
		scope.loading.set(Boolean.TRUE.equals(state.loading()));
		return scope;
	}
}
