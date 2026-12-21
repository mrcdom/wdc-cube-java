package br.com.wdc.store.view.teavm.views.dialog;

import java.util.List;

import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.view.teavm.app.StoreTeaVMApplication;

/** A question answered yes or no; closed any other way, the answer is no. */
public class ConfirmView extends AbstractDialogView<ConfirmScope<Message>> {

    private static int seq;

    public ConfirmView(StoreTeaVMApplication app, ConfirmScope<Message> scope) {
        super("confirm-" + (++seq), app, scope);
    }

    @Override
    protected String accent() {
        return Sel.ACCENT_INFO;
    }

    @Override
    protected String icon() {
        return Sel.ICON_QUESTION;
    }

    @Override
    protected Message title() {
        var title = this.scope.title.get();
        return title != null ? title : Messages.dialogConfirmTitle();
    }

    @Override
    protected Message message() {
        return this.scope.message.get();
    }

    @Override
    protected List<Choice> choices() {
        return List.of(
                new Choice("no", Messages.dialogNo(), "secondary", this.scope.onNo::run),
                new Choice("yes", Messages.dialogYes(), "accent", this.scope.onYes::run));
    }

    @Override
    protected void dismissed() {
        this.scope.onNo.run();
    }
}
