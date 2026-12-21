package br.com.wdc.store.view.teavm.views.dialog;

import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.teavm.app.StoreTeaVMApplication;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.dialog.DialogSharedView;
import br.com.wdc.store.view.teavm.views.AbstractVDomView;

/**
 * A notice the user closes, its accent and default title by its severity; closed any other way, it is closed. The
 * answer goes as an action of the view.
 */
public class AlertView extends AbstractVDomView<AlertScope<Message>> {

    private static int seq;

    private final DialogSharedView shared;

    public AlertView(StoreTeaVMApplication app, AlertScope<Message> scope) {
        super("alert-" + (++seq), app, scope);
        DialogSharedView.prepareHost(this.element);

        this.shared = new DialogSharedView();
        this.shared.contentSupplier = () -> DialogSharedView.Content
                .alert(scope.severity.get(), scope.title.get(), scope.message.get(), scope.onClose::run);
        this.shared.runAnswer = this::safeAction;
    }

    @Override
    protected VNode render() {
        return this.shared.renderTree();
    }
}
