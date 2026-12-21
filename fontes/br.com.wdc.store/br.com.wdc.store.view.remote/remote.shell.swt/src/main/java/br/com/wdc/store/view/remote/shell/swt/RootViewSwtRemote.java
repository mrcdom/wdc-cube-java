package br.com.wdc.store.view.remote.shell.swt;

import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.presentation.presenter.RootScope;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.RootScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.RootViewSwt;

class RootViewSwtRemote extends RootViewSwt {

	public static final String CID = RootScopeContract.RootEmitter.CLASS_ID;

	final String vsid;
	final RemoteViewContext ctx;

	/** The dialog on screen, over the content; {@code null} for none. */
	private DialogViewSwtRemote shownDialog;

	RootViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.scopeSupplier = this::scopeSupplierImpl;
	}

	@Override
	public void doUpdate() {
		super.doUpdate();
		// The dialog the root names (a confirmation, an alert): a modal shell over the content, held while named
		var s = this.ctx.scope(this.vsid);
		var dialogId = s != null ? new RootScopeContract.RootState(s.values()).dialogViewId() : null;
		var dialog = dialogId != null && this.hold(this.ctx.viewLookup(dialogId)) instanceof DialogViewSwtRemote d ? d
				: null;
		if (dialog != this.shownDialog) {
			if (this.shownDialog != null) {
				this.shownDialog.hide();
			}
			this.shownDialog = dialog;
		}
		if (dialog != null) {
			dialog.show();
		}
	}

	private RootScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new RootScopeContract.RootState(s.values());
		var scope = new RootScope();
		var contentId = state.contentViewId();
		if (contentId != null) {
			scope.content.set(this.ctx.drawnBy(new Scope() {
			}, contentId));
		}
		scope.errorMessage.set(WireMessages.messageOf(state.errorMessage()));
		var errorSeq = state.errorSeq();
		scope.errorSeq.set(errorSeq != null ? errorSeq : 0);
		return scope;
	}
}
