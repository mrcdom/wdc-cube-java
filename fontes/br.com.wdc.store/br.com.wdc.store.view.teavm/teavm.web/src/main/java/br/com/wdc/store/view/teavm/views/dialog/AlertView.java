package br.com.wdc.store.view.teavm.views.dialog;

import java.util.List;

import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.view.teavm.app.StoreTeaVMApplication;

/** A notice the user closes, its accent and default title by its severity; closed any other way, it is closed. */
public class AlertView extends AbstractDialogView<AlertScope<Message>> {

    private static int seq;

    public AlertView(StoreTeaVMApplication app, AlertScope<Message> scope) {
        super("alert-" + (++seq), app, scope);
    }

    private AlertSeverity severity() {
        var severity = this.scope.severity.get();
        return severity != null ? severity : AlertSeverity.INFO;
    }

    @Override
    protected String accent() {
        return switch (this.severity()) {
            case INFO -> Sel.ACCENT_INFO;
            case SUCCESS -> Sel.ACCENT_SUCCESS;
            case WARNING -> Sel.ACCENT_WARNING;
            case ERROR -> Sel.ACCENT_ERROR;
        };
    }

    @Override
    protected String icon() {
        return switch (this.severity()) {
            case INFO -> Sel.ICON_INFO;
            case SUCCESS -> Sel.ICON_SUCCESS;
            case WARNING -> Sel.ICON_WARNING;
            case ERROR -> Sel.ICON_ERROR;
        };
    }

    @Override
    protected Message title() {
        var title = this.scope.title.get();
        if (title != null) {
            return title;
        }
        return switch (this.severity()) {
            case INFO -> Messages.dialogAlertTitleInfo();
            case SUCCESS -> Messages.dialogAlertTitleSuccess();
            case WARNING -> Messages.dialogAlertTitleWarning();
            case ERROR -> Messages.dialogAlertTitleError();
        };
    }

    @Override
    protected Message message() {
        return this.scope.message.get();
    }

    @Override
    protected List<Choice> choices() {
        return List.of(new Choice("close", Messages.dialogClose(), "accent", this.scope.onClose::run));
    }

    @Override
    protected void dismissed() {
        this.scope.onClose.run();
    }
}
