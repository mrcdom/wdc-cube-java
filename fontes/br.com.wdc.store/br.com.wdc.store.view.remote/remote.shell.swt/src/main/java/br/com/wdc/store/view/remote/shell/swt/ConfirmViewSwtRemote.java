package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.remote.shell.swt.contract.br.com.wdc.framework.cube.ConfirmScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.ConfirmViewSwt;

/** A question of the host: the shared view, reading what the host sent and answering through its emitter. */
class ConfirmViewSwtRemote extends ConfirmViewSwt {

	public static final String CID = ConfirmScopeContract.ConfirmEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final ConfirmScopeContract.ConfirmEmitter send;

	ConfirmViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.send = new ConfirmScopeContract.ConfirmEmitter(ctx.sink(vsid));
		this.onYes = this::callOnYes;
		this.onNo = this::callOnNo;
	}

	private void callOnYes() {
		this.send.onYes();
	}

	private void callOnNo() {
		this.send.onNo();
	}

	private ConfirmScopeContract.ConfirmState state() {
		var s = this.ctx.scope(this.vsid);
		return new ConfirmScopeContract.ConfirmState(s != null ? s.values() : null);
	}

	@Override
	protected Message title() {
		return WireMessages.messageOf(this.state().title());
	}

	@Override
	protected Message message() {
		return WireMessages.messageOf(this.state().message());
	}
}
