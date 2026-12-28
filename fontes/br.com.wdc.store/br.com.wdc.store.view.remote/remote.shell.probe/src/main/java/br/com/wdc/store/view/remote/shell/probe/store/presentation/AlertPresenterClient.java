package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.br.com.wdc.framework.cube.AlertScopeContract.AlertEmitter;
import br.com.wdc.store.view.remote.shell.probe.store.contract.br.com.wdc.framework.cube.AlertScopeContract.AlertState;
import br.com.wdc.store.view.remote.shell.probe.store.contract.br.com.wdc.framework.cube.AlertSeverityContract;
import br.com.wdc.store.view.remote.shell.probe.store.contract.br.com.wdc.store.i18n.MessageContract;

/**
 * Client mirror of an alert ({@code AlertScope}, classId {@value AlertEmitter#CLASS_ID}): a notice the user closes,
 * drawn by the root over the content ({@link RootPresenterClient#dialogViewId()}) — the price changed (SUCCESS), a
 * purchase refused because the prices changed (WARNING).
 * <p>
 * Events: {@link AlertEmitter}.
 */
public class AlertPresenterClient extends StorePresenterClient {

    /** The alert among the views the server sent, if one is on screen. */
    public static Optional<AlertPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(AlertEmitter.CLASS_ID, AlertPresenterClient.class);
    }

    /**
     * The alert on screen.
     *
     * @throws IllegalStateException when none is
     */
    public static AlertPresenterClient required(HostClient client) {
        return getFirst(client).orElseThrow(() -> new IllegalStateException("No alert on screen"));
    }

    public AlertPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    public HostResponse onClose() throws InterruptedException, TimeoutException {
        return send(sink -> new AlertEmitter(sink).onClose());
    }

    // :: Scope accessors

    /** How it reads; {@code null} for none. */
    public AlertSeverityContract severity() {
        return state().severity();
    }

    /** What it says: the key of its text, or {@code null}. */
    public String messageKey() {
        MessageContract message = state().message();
        return message != null ? message.key() : null;
    }

    private AlertState state() {
        return new AlertState(values());
    }
}
