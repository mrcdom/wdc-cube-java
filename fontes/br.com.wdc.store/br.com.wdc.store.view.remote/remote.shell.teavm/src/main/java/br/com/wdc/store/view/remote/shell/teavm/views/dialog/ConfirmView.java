package br.com.wdc.store.view.remote.shell.teavm.views.dialog;

import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.remote.shell.teavm.contract.br.com.wdc.framework.cube.ConfirmScopeContract;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.dialog.DialogSharedView;

/**
 * A question answered yes or no; closed any other way, the answer is no. The answer goes once: a second click while
 * the server takes the dialog away sends nothing.
 */
public class ConfirmView extends AbstractRemoteView {

    public static final String VIEW_ID = ConfirmScopeContract.ConfirmEmitter.CLASS_ID;

    private final ConfirmScopeContract.ConfirmEmitter send = new ConfirmScopeContract.ConfirmEmitter(sink);

    private final DialogSharedView shared;

    public ConfirmView(String vsid) {
        super(vsid);
        DialogSharedView.prepareHost(getElement());

        this.shared = new DialogSharedView();
        this.shared.contentSupplier = this::content;
    }

    @Override
    protected VNode render() {
        return shared.renderTree();
    }

    private DialogSharedView.Content content() {
        var state = new ConfirmScopeContract.ConfirmState(scope().getValues());
        return DialogSharedView.Content.confirm(message(state.title()), message(state.message()), send::onNo,
                send::onYes);
    }
}
