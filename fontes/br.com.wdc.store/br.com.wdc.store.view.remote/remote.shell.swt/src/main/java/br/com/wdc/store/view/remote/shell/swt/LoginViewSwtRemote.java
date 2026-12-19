package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.store.presentation.presenter.open.login.LoginScope;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.open.login.LoginScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.LoginViewSwt;

class LoginViewSwtRemote extends LoginViewSwt {

	public static final String CID = LoginScopeContract.LoginEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final ViewContract.EventSink sink;
	final LoginScopeContract.LoginEmitter send;

	LoginViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.send = new LoginScopeContract.LoginEmitter(this.sink);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onEnter = this::callOnEnter;
	}

	/** The password goes out ciphered with the key of the connection. */
	private void callOnEnter(String user, String pass) {
		this.send.onEnter(user, pass);
	}

	private LoginScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new LoginScopeContract.LoginState(s.values());
		var scope = new LoginScope();
		scope.userName.set(state.userName());
		scope.error.set(WireMessages.errorOf(state.error()));
		scope.loading.set(Boolean.TRUE.equals(state.loading()));
		return scope;
	}
}
