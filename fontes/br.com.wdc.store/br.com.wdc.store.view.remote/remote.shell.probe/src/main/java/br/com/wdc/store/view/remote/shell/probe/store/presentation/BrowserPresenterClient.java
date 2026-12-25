package br.com.wdc.store.view.remote.shell.probe.store.presentation;

import java.util.List;
import java.util.concurrent.TimeoutException;

import br.com.wdc.framework.cube.remote.bridge.java.AbstractPresenterClient;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;

/**
 * Client mirror of {@code RemoteBrowserPresenter} (classId {@value #CLASS_ID}).
 * <p>
 * The browser presenter is the top of the server-side view composition tree.
 * Its instanceId is always {@code "7b32e816a191:0"} ({@link HostClient#BROWSER_VSID}).
 *
 * <pre>
 * browser (7b32e816a191:0)      ← this presenter
 *   └── contentViewId → RootPresenter (f2d345c4a610:N)
 *         └── contentViewId → active page
 * </pre>
 *
 * Scope fields: {@code alertMessage} ({@code {id, args}}, or none), {@code contentViewId}; and the client's own
 * {@code error} ({@code {numAttempt, delay}}) while it reconnects.
 *
 * <pre>
 * Events:
 *   1  → onAlertOk()     no params
 *   2  → onKeepAlive()   no params
 *  -1  → start(path)     page start: the client sends it itself, with the address it starts at
 *  -2  → navigate(path)  history (back/forward) to a signed address — HostClient.navigate()
 * </pre>
 */
public class BrowserPresenterClient extends AbstractPresenterClient {

    public static final String CLASS_ID = "7b32e816a191";

    /**
     * Returns the browser presenter. The instanceId is always {@link HostClient#BROWSER_VSID}.
     */
    public static BrowserPresenterClient get(HostClient client) {
        return client.presenterByInstanceId(HostClient.BROWSER_VSID, BrowserPresenterClient.class);
    }

    public BrowserPresenterClient(HostClient client, String vsid) {
        super(vsid, client);
    }

    // :: Events

    /** Confirms the current alert dialog. */
    public HostResponse onAlertOk() throws InterruptedException, TimeoutException {
        return submit(1);
    }

    /** Sends the keep-alive (the browser view's event 2) to extend the server session lifetime. */
    public HostResponse onKeepAlive() throws InterruptedException, TimeoutException {
        return submit(2);
    }

    // :: Scope accessors

    /**
     * Returns the instanceId of the currently active root/frame presenter,
     * or {@code null} if not yet populated.
     */
    public String contentViewId() {
        var s = scope();
        return s != null ? s.getString("contentViewId") : null;
    }

    /**
     * Returns the code of the alert on screen ({@code alertMessage.id}; {@code -1} is an unexpected error, or the
     * client's own when the page stopped), {@code 0} when there is none.
     */
    public int alertId() {
        var s = scope();
        if (s == null) return 0;
        return s.getMap("alertMessage").get("id") instanceof Number id ? id.intValue() : 0;
    }

    /**
     * Returns the arguments of the alert on screen ({@code alertMessage.args}) as strings, or an empty list when no
     * alert is active.
     */
    public List<String> alertArgs() {
        var s = scope();
        if (s == null) return List.of();
        if (s.getMap("alertMessage").get("args") instanceof List<?> args) {
            return args.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    /**
     * Returns {@code true} if an alert dialog is currently active.
     */
    public boolean hasAlert() {
        var s = scope();
        return s != null && !s.getMap("alertMessage").isEmpty();
    }

    // :: Composition helpers

    /**
     * Returns the root/frame presenter by following {@code contentViewId} from this presenter's scope.
     *
     * @throws IllegalStateException if no root presenter is currently active
     */
    public RootPresenterClient root() {
        var id = contentViewId();
        if (id == null) throw new IllegalStateException(
                "No active root presenter in BrowserPresenter — contentViewId is null");
        return client.presenterByInstanceId(id, RootPresenterClient.class);
    }
}
