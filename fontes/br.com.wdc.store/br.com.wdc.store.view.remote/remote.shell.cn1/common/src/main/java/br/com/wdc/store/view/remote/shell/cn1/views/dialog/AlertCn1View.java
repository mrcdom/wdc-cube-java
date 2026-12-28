package br.com.wdc.store.view.remote.shell.cn1.views.dialog;

import com.codename1.ui.Container;
import com.codename1.ui.FontImage;

import br.com.wdc.store.view.remote.shell.cn1.StoreCn1RemoteApp;
import br.com.wdc.store.view.remote.shell.cn1.bridge.BridgeSession;
import br.com.wdc.store.view.remote.shell.cn1.contract.br.com.wdc.framework.cube.AlertScopeContract;
import br.com.wdc.store.view.remote.shell.cn1.contract.br.com.wdc.framework.cube.AlertSeverityContract;
import br.com.wdc.store.view.remote.shell.cn1.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.cn1.i18n.Texts;
import br.com.wdc.store.view.remote.shell.cn1.theme.Colors;

/**
 * A notice the user closes (classId {@value AlertScopeContract.AlertEmitter#CLASS_ID}): its severity picks the icon,
 * the accent colour and the default title. Closed any other way, it is closed.
 */
public class AlertCn1View extends AbstractDialogCn1View {

    private final AlertScopeContract.AlertEmitter send = new AlertScopeContract.AlertEmitter(sink);

    public AlertCn1View(String vsid, BridgeSession session, StoreCn1RemoteApp app) {
        super(vsid, session, app);
    }

    @Override
    protected void addButtons(Container actions) {
        actions.add(button(Texts.text(StoreMessages.DIALOG_CLOSE), true, this::onClose));
    }

    private void onClose() {
        send.onClose();
    }

    @Override
    protected void onDismiss() {
        send.onClose();
    }

    @Override
    public void doUpdate() {
        AlertScopeContract.AlertState state = new AlertScopeContract.AlertState(scope());
        AlertSeverityContract severity = state.severity();
        char icon;
        int accent;
        String defaultTitle;
        if (severity == AlertSeverityContract.SUCCESS) {
            icon = FontImage.MATERIAL_CHECK_CIRCLE;
            accent = Colors.SUCCESS;
            defaultTitle = StoreMessages.DIALOG_ALERT_TITLE_SUCCESS;
        } else if (severity == AlertSeverityContract.WARNING) {
            icon = FontImage.MATERIAL_WARNING;
            accent = Colors.WARNING;
            defaultTitle = StoreMessages.DIALOG_ALERT_TITLE_WARNING;
        } else if (severity == AlertSeverityContract.ERROR) {
            icon = FontImage.MATERIAL_ERROR;
            accent = Colors.ERROR;
            defaultTitle = StoreMessages.DIALOG_ALERT_TITLE_ERROR;
        } else {
            icon = FontImage.MATERIAL_INFO;
            accent = Colors.ACCENT;
            defaultTitle = StoreMessages.DIALOG_ALERT_TITLE_INFO;
        }
        String title = textOf(state.title());
        show(icon, accent, title.isEmpty() ? Texts.text(defaultTitle) : title, textOf(state.message()));
    }
}
