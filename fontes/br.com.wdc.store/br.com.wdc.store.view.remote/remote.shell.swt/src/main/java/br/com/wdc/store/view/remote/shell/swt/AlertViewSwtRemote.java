package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.remote.shell.swt.contract.br.com.wdc.framework.cube.AlertScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.AlertViewSwt;

/** A notice of the host: the shared view, reading what the host sent and answering through its emitter. */
class AlertViewSwtRemote extends AlertViewSwt {

	public static final String CID = AlertScopeContract.AlertEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;
	final AlertScopeContract.AlertEmitter send;

	AlertViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.send = new AlertScopeContract.AlertEmitter(ctx.sink(vsid));
		this.onClose = this::callOnClose;
	}

	private void callOnClose() {
		this.send.onClose();
	}

	private AlertScopeContract.AlertState state() {
		var s = this.ctx.scope(this.vsid);
		return new AlertScopeContract.AlertState(s != null ? s.values() : null);
	}

	/** The severity the host named; {@code null} for none or one this shell does not know. */
	@Override
	protected AlertSeverity severity() {
		var name = this.state().severity();
		for (var severity : AlertSeverity.values()) {
			if (severity.name().equals(name)) {
				return severity;
			}
		}
		return null;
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
