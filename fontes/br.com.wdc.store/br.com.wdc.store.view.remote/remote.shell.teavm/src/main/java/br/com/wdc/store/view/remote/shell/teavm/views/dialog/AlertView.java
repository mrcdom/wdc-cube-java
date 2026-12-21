package br.com.wdc.store.view.remote.shell.teavm.views.dialog;

import java.util.List;

import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.view.remote.shell.teavm.contract.br.com.wdc.framework.cube.AlertScopeContract;

/** A notice the user closes, its accent and default title by its severity; closed any other way, it is closed. */
public class AlertView extends AbstractDialogView {

    public static final String VIEW_ID = AlertScopeContract.AlertEmitter.CLASS_ID;

    private final AlertScopeContract.AlertEmitter send = new AlertScopeContract.AlertEmitter(sink);

    public AlertView(String vsid) {
        super(vsid);
    }

    private AlertScopeContract.AlertState state() {
        return new AlertScopeContract.AlertState(scope().getValues());
    }

    private String severity() {
        var severity = state().severity();
        return severity != null ? severity : "INFO";
    }

    @Override
    protected String accent() {
        return switch (severity()) {
            case "SUCCESS" -> Sel.ACCENT_SUCCESS;
            case "WARNING" -> Sel.ACCENT_WARNING;
            case "ERROR" -> Sel.ACCENT_ERROR;
            default -> Sel.ACCENT_INFO;
        };
    }

    @Override
    protected String icon() {
        return switch (severity()) {
            case "SUCCESS" -> Sel.ICON_SUCCESS;
            case "WARNING" -> Sel.ICON_WARNING;
            case "ERROR" -> Sel.ICON_ERROR;
            default -> Sel.ICON_INFO;
        };
    }

    @Override
    protected Message title() {
        var title = message(state().title());
        if (title != null) {
            return title;
        }
        return switch (severity()) {
            case "SUCCESS" -> Messages.dialogAlertTitleSuccess();
            case "WARNING" -> Messages.dialogAlertTitleWarning();
            case "ERROR" -> Messages.dialogAlertTitleError();
            default -> Messages.dialogAlertTitleInfo();
        };
    }

    @Override
    protected Message message() {
        return message(state().message());
    }

    @Override
    protected List<Choice> choices() {
        return List.of(new Choice("close", Messages.dialogClose(), "accent", send::onClose));
    }

    @Override
    protected void dismissed() {
        send.onClose();
    }
}
