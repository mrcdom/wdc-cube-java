package br.com.wdc.store.view.remote.shell.teavm.views.dialog;

import java.util.List;

import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.view.remote.shell.teavm.contract.br.com.wdc.framework.cube.ConfirmScopeContract;

/** A question answered yes or no; closed any other way, the answer is no. */
public class ConfirmView extends AbstractDialogView {

    public static final String VIEW_ID = ConfirmScopeContract.ConfirmEmitter.CLASS_ID;

    private final ConfirmScopeContract.ConfirmEmitter send = new ConfirmScopeContract.ConfirmEmitter(sink);

    public ConfirmView(String vsid) {
        super(vsid);
    }

    private ConfirmScopeContract.ConfirmState state() {
        return new ConfirmScopeContract.ConfirmState(scope().getValues());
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
        var title = message(state().title());
        return title != null ? title : Messages.dialogConfirmTitle();
    }

    @Override
    protected Message message() {
        return message(state().message());
    }

    @Override
    protected List<Choice> choices() {
        return List.of(
                new Choice("no", Messages.dialogNo(), "secondary", send::onNo),
                new Choice("yes", Messages.dialogYes(), "accent", send::onYes));
    }

    @Override
    protected void dismissed() {
        send.onNo();
    }
}
