package br.com.wdc.store.view.remote.shell.cn1.views;

import com.codename1.components.ToastBar;
import com.codename1.ui.Container;
import com.codename1.ui.layouts.LayeredLayout;

import br.com.wdc.store.view.remote.shell.cn1.StoreCn1RemoteApp;
import br.com.wdc.store.view.remote.shell.cn1.bridge.AbstractCn1View;
import br.com.wdc.store.view.remote.shell.cn1.bridge.BridgeSession;
import br.com.wdc.store.view.remote.shell.cn1.contract.presenter.RootScopeContract;
import br.com.wdc.store.view.remote.shell.cn1.util.Cn1Dom;
import br.com.wdc.store.view.remote.shell.cn1.util.Guard;
import br.com.wdc.store.view.remote.shell.cn1.util.Json;
import br.com.wdc.store.view.remote.shell.cn1.views.dialog.AbstractDialogCn1View;
import br.com.wdc.store.view.remote.shell.cn1.widgets.Slot;

/**
 * App root (classId {@value RootScopeContract.RootEmitter#CLASS_ID}) — mounts the content view (login or home), over it
 * the dialog on screen ({@code dialogViewId}: a confirmation or an alert, modal), and shows each unexpected error of the
 * presenters ({@code errorMessage}) as a toast.
 */
public class RootCn1View extends AbstractCn1View {


    private Slot slot;
    /** The dialog's layer, over the content; hidden when there is none, so that it takes no taps. */
    private Slot dialogSlot;

    /** The dialog on screen, or {@code null}. */
    private AbstractDialogCn1View dialog;

    /** The count of the last unexpected error shown: a toast goes out only for a new one. */
    private int shownErrorSeq;

    public RootCn1View(String vsid, BridgeSession session, StoreCn1RemoteApp app) {
        super(vsid, session, app);
    }

    @Override
    protected Container build() {
        return Cn1Dom.render(new LayeredLayout(), (dom, r) -> {
            slot = dom.slot();
            dialogSlot = dom.slot();
        });
    }

    /**
     * Shows a new unexpected error as a toast, <b>mounts</b> the content screen (login/home) and, over it, the dialog
     * on screen, if any. The action that
     * failed changed nothing, so the content stays. The child's data update is dispatched by the bridge (the flush
     * dispatches doUpdate per received scope), so there is no manual propagation here.
     */
    @Override
    public void doUpdate() {
        RootScopeContract.RootState state = new RootScopeContract.RootState(scope());
        int errorSeq = Json.intOf(state.errorSeq());
        if (errorSeq != shownErrorSeq) {
            shownErrorSeq = errorSeq;
            String message = textOf(state.errorMessage());
            if (!message.isEmpty()) {
                ToastBar.showErrorMessage(message);
            }
        }
        slot.mount(childElement(Json.text(state.contentViewId())));
        AbstractCn1View view = childView(Json.text(state.dialogViewId()));
        this.dialog = view instanceof AbstractDialogCn1View ? (AbstractDialogCn1View) view : null;
        dialogSlot.mount(view != null ? view.getElement() : null);
        Guard.visible(dialogSlot, view != null);
    }

    /**
     * The device's Back key: closes the dialog on screen as a tap on its scrim does.
     *
     * @return whether a dialog was on screen
     */
    public boolean dismissDialog() {
        if (dialog == null) {
            return false;
        }
        dialog.dismiss();
        return true;
    }
}
