package br.com.wdc.store.view.teavm.views.dialog;

import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.teavm.app.StoreTeaVMApplication;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.dialog.DialogSharedView;
import br.com.wdc.store.view.teavm.views.AbstractVDomView;

/** A question answered yes or no; closed any other way, the answer is no. The answer goes as an action of the view. */
public class ConfirmView extends AbstractVDomView<ConfirmScope<Message>> {

    private static int seq;

    private final DialogSharedView shared;

    public ConfirmView(StoreTeaVMApplication app, ConfirmScope<Message> scope) {
        super("confirm-" + (++seq), app, scope);
        DialogSharedView.prepareHost(this.element);

        this.shared = new DialogSharedView();
        this.shared.contentSupplier = () -> DialogSharedView.Content
                .confirm(scope.title.get(), scope.message.get(), scope.onNo::run, scope.onYes::run);
        this.shared.runAnswer = this::safeAction;
    }

    @Override
    protected VNode render() {
        return this.shared.renderTree();
    }
}
