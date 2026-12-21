package br.com.wdc.store.view.remote.shell.swt;

import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;

import br.com.wdc.store.design.StoreTokens;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.swt.contract.br.com.wdc.framework.cube.AlertScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.theme.Theme;
import br.com.wdc.store.view.swt.util.I18n;

/** A notice of the host, closed with OK or any other way; its severity picks its title and colour. */
class AlertViewSwtRemote extends DialogViewSwtRemote {

	public static final String CID = AlertScopeContract.AlertEmitter.CLASS_ID;

	/** The warning's colour, from its design token (the theme has none of its own). */
	private static final Color WARNING = new Color(Display.getDefault(), (StoreTokens.COLOR_WARNING >> 16) & 0xFF,
			(StoreTokens.COLOR_WARNING >> 8) & 0xFF, StoreTokens.COLOR_WARNING & 0xFF);

	final AlertScopeContract.AlertEmitter send;

	AlertViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super("alert", app, vsid, ctx);
		this.send = new AlertScopeContract.AlertEmitter(ctx.sink(vsid));
	}

	private AlertScopeContract.AlertState state() {
		var s = this.ctx.scope(this.vsid);
		return new AlertScopeContract.AlertState(s != null ? s.values() : null);
	}

	private String severity() {
		var severity = this.state().severity();
		return severity != null ? severity : "INFO";
	}

	@Override
	protected void dismissed() {
		this.send.onClose();
	}

	@Override
	protected Button createButtons(Composite bar) {
		return this.button(bar, I18n.text(StoreMessages.DIALOG_CLOSE), this.send::onClose);
	}

	@Override
	protected String titleText() {
		var title = WireMessages.messageOf(this.state().title());
		if (title != null) {
			return I18n.text(title);
		}
		return I18n.text(switch (this.severity()) {
			case "SUCCESS" -> StoreMessages.DIALOG_ALERT_TITLE_SUCCESS;
			case "WARNING" -> StoreMessages.DIALOG_ALERT_TITLE_WARNING;
			case "ERROR" -> StoreMessages.DIALOG_ALERT_TITLE_ERROR;
			default -> StoreMessages.DIALOG_ALERT_TITLE_INFO;
		});
	}

	@Override
	protected String messageText() {
		var message = WireMessages.messageOf(this.state().message());
		return message != null ? I18n.text(message) : "";
	}

	@Override
	protected Color accent() {
		return switch (this.severity()) {
			case "SUCCESS" -> Theme.FG_SUCCESS;
			case "WARNING" -> WARNING;
			case "ERROR" -> Theme.FG_ERROR;
			default -> Theme.PRIMARY_BLUE;
		};
	}
}
