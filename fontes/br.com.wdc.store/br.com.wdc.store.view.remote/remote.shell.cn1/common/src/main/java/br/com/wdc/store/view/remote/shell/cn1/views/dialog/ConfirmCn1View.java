package br.com.wdc.store.view.remote.shell.cn1.views.dialog;

import com.codename1.ui.Container;
import com.codename1.ui.FontImage;

import br.com.wdc.store.view.remote.shell.cn1.StoreCn1RemoteApp;
import br.com.wdc.store.view.remote.shell.cn1.bridge.BridgeSession;
import br.com.wdc.store.view.remote.shell.cn1.contract.br.com.wdc.framework.cube.ConfirmScopeContract;
import br.com.wdc.store.view.remote.shell.cn1.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.cn1.i18n.Texts;
import br.com.wdc.store.view.remote.shell.cn1.theme.Colors;

/**
 * A question to the user (classId {@value ConfirmScopeContract.ConfirmEmitter#CLASS_ID}), answered Yes or No; closed
 * any other way, it is No.
 */
public class ConfirmCn1View extends AbstractDialogCn1View {

    private final ConfirmScopeContract.ConfirmEmitter send = new ConfirmScopeContract.ConfirmEmitter(sink);

    public ConfirmCn1View(String vsid, BridgeSession session, StoreCn1RemoteApp app) {
        super(vsid, session, app);
    }

    @Override
    protected void addButtons(Container actions) {
        actions.add(button(Texts.text(StoreMessages.DIALOG_NO), false, this::onNo));
        actions.add(button(Texts.text(StoreMessages.DIALOG_YES), true, this::onYes));
    }

    private void onYes() {
        send.onYes();
    }

    private void onNo() {
        send.onNo();
    }

    @Override
    protected void onDismiss() {
        send.onNo();
    }

    @Override
    public void doUpdate() {
        ConfirmScopeContract.ConfirmState state = new ConfirmScopeContract.ConfirmState(scope());
        String title = textOf(state.title());
        show(FontImage.MATERIAL_HELP_OUTLINE, Colors.ACCENT,
                title.isEmpty() ? Texts.text(StoreMessages.DIALOG_CONFIRM_TITLE) : title,
                textOf(state.message()));
    }
}
