package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.Optional;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.store.view.remote.shell.probe.store.contract.br.com.wdc.framework.cube.ConfirmScopeContract.ConfirmEmitter;
import br.com.wdc.store.view.remote.shell.probe.store.contract.br.com.wdc.framework.cube.ConfirmScopeContract.ConfirmState;
import br.com.wdc.store.view.remote.shell.probe.store.contract.br.com.wdc.store.i18n.MessageContract;

/**
 * Client mirror of a confirmation ({@code ConfirmScope}, classId {@value ConfirmEmitter#CLASS_ID}): the question the
 * application asks before removing a cart item, signing out or changing a price, drawn by the root over the content
 * ({@link RootPresenterClient#dialogViewId()}). The action asked for happens only on {@link #onYes()}.
 * <p>
 * Events: {@link ConfirmEmitter}.
 */
public class ConfirmPresenterClient extends StorePresenterClient {

    /** The confirmation among the views the server sent, if one is on screen. */
    public static Optional<ConfirmPresenterClient> getFirst(HostClient client) {
        return client.firstPresenterByClass(ConfirmEmitter.CLASS_ID, ConfirmPresenterClient.class);
    }

    /**
     * The confirmation on screen.
     *
     * @throws IllegalStateException when none is
     */
    public static ConfirmPresenterClient required(HostClient client) {
        return getFirst(client).orElseThrow(() -> new IllegalStateException("No confirmation on screen"));
    }

    public ConfirmPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    public HostResponse onYes() throws InterruptedException, TimeoutException {
        return send(sink -> new ConfirmEmitter(sink).onYes());
    }

    public HostResponse onNo() throws InterruptedException, TimeoutException {
        return send(sink -> new ConfirmEmitter(sink).onNo());
    }

    // :: Scope accessors

    /** What is asked: the key of its text, or {@code null}. */
    public String messageKey() {
        MessageContract message = state().message();
        return message != null ? message.key() : null;
    }

    private ConfirmState state() {
        return new ConfirmState(values());
    }
}
