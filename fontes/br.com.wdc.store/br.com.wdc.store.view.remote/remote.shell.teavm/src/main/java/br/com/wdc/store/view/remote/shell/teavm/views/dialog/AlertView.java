package br.com.wdc.store.view.remote.shell.teavm.views.dialog;

import br.com.wdc.framework.cube.AlertSeverity;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.remote.shell.teavm.contract.br.com.wdc.framework.cube.AlertScopeContract;
import br.com.wdc.store.view.remote.shell.teavm.contract.br.com.wdc.framework.cube.AlertSeverityContract;
import br.com.wdc.store.view.teavm.commons.VNode;
import br.com.wdc.store.view.teavm.commons.views.dialog.DialogSharedView;

/**
 * A notice the user closes, its accent and default title by its severity; closed any other way, it is closed. The
 * answer goes once: a second click while the server takes the dialog away sends nothing.
 */
public class AlertView extends AbstractRemoteView {

    public static final String VIEW_ID = AlertScopeContract.AlertEmitter.CLASS_ID;

    private final AlertScopeContract.AlertEmitter send = new AlertScopeContract.AlertEmitter(sink);

    private final DialogSharedView shared;

    public AlertView(String vsid) {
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
        var state = new AlertScopeContract.AlertState(scope().getValues());
        return DialogSharedView.Content.alert(severity(state.severity()), message(state.title()),
                message(state.message()), send::onClose);
    }

    /** The shared view's severity; one this client does not know is {@code null}, shown as information. */
    private static AlertSeverity severity(AlertSeverityContract severity) {
        return severity != null ? AlertSeverity.valueOf(severity.name()) : null;
    }
}
