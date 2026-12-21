package br.com.wdc.store.view.remote.shell.swt;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;

import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.swt.contract.br.com.wdc.framework.cube.ConfirmScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.theme.Theme;
import br.com.wdc.store.view.swt.util.I18n;

/** A question of the host, answered Yes or No; closing it any other way is No. */
class ConfirmViewSwtRemote extends DialogViewSwtRemote {

	public static final String CID = ConfirmScopeContract.ConfirmEmitter.CLASS_ID;

	final ConfirmScopeContract.ConfirmEmitter send;

	ConfirmViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super("confirm", app, vsid, ctx);
		this.send = new ConfirmScopeContract.ConfirmEmitter(ctx.sink(vsid));
	}

	private ConfirmScopeContract.ConfirmState state() {
		var s = this.ctx.scope(this.vsid);
		return new ConfirmScopeContract.ConfirmState(s != null ? s.values() : null);
	}

	@Override
	protected void dismissed() {
		this.send.onNo();
	}

	@Override
	protected Button createButtons(Composite bar) {
		this.button(bar, I18n.text(StoreMessages.DIALOG_NO), this.send::onNo);
		return this.button(bar, I18n.text(StoreMessages.DIALOG_YES), this.send::onYes);
	}

	@Override
	protected String titleText() {
		var title = WireMessages.messageOf(this.state().title());
		return title != null ? I18n.text(title) : I18n.text(StoreMessages.DIALOG_CONFIRM_TITLE);
	}

	@Override
	protected String messageText() {
		var message = WireMessages.messageOf(this.state().message());
		return message != null ? I18n.text(message) : "";
	}

	@Override
	protected Color accent() {
		return Theme.PRIMARY_BLUE;
	}
}
