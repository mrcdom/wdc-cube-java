package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Controls reconnection with a growing wait. A socket that drops is one failed attempt, shown on the client's own copy
 * of the browser's scope as {@value #ERROR_FIELD}: {@code {"numAttempt", "delay"}}, data only (the host never sends
 * it). The count of attempts goes back to zero only once the host answers a message after the handshake
 * ({@link #reset}): a socket that opens, or a handshake answered, does not prove the session works, and a session the
 * host cannot make closes right after them (1011), to be tried again later.
 */
public class ReconnectController {

    /** The browser scope's field of the failed attempt. */
    public static final String ERROR_FIELD = "error";

    private final ScopeCoordinator app;

    int count = 0;
    int reconnectHandler = 0;
    int delay = 0;

    public ReconnectController(ScopeCoordinator app) {
        this.app = app;
    }

    /**
     * The session's WebSocket address, read when a connection opens, once the session id is known: it carries only the
     * id's route, which opens nothing; the handshake proves the session with the whole id.
     */
    String url() {
        return app.getBaseWebSocketUrl() + "/dispatcher/" + Handshake.routeOf(app.id);
    }

    public void close() {
        if (reconnectHandler != 0) {
            app.browser.clearInterval(reconnectHandler);
            reconnectHandler = 0;
        }
    }

    public void reconnect() {
        this.count++;
        this.delay = Math.min(2000 * this.count, 120000);

        var bvScope = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (bvScope != null) {
            showAttempt(bvScope);
            bvScope.forceUpdate();
        }

        if (reconnectHandler == 0) {
            reconnectHandler = app.browser.setInterval(this::check, 1000);
        }
    }

    private void showAttempt(ViewBinding bvScope) {
        var error = new LinkedHashMap<String, Object>();
        error.put("numAttempt", count);
        error.put("delay", delay);
        bvScope.getValues().put(ERROR_FIELD, error);
    }

    private void check() {
        var bvScope = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (bvScope == null) {
            reset();
            return;
        }

        if (app.isConnected) {
            pause();
            return;
        }

        if (delay > 0) {
            delay -= 1000;
            if (delay < 0) delay = 0;
        }

        showAttempt(bvScope);
        bvScope.forceUpdate();

        if (delay <= 0) {
            app.browser.setTimeout(app::assureContextExchangerIsConnected, 16);
        }
    }

    /**
     * A connection is open: the countdown stops, but the count stays, so a session the host closes again right away is
     * tried again after a longer wait. The attempt stays on the browser's scope, with no time left, until the handshake
     * is answered ({@link #connected}): until then the page takes no event, and shows it.
     */
    void pause() {
        delay = 0;
        close();
        var browserView = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (browserView != null && browserView.getValues().get(ERROR_FIELD) instanceof Map<?, ?> error
                && error.get("delay") instanceof Number left && left.doubleValue() != 0) {
            showAttempt(browserView);
            browserView.forceUpdate();
        }
    }

    /** A handshake was answered: the page takes events again, and the attempt goes. The count stays. */
    void connected() {
        var browserView = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (browserView != null && browserView.getValues().remove(ERROR_FIELD) != null) {
            browserView.forceUpdate();
        }
    }

    /** The host answered on this connection: the session works, and the count of attempts starts over. */
    public void reset() {
        var browserView = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (browserView != null && browserView.getValues().remove(ERROR_FIELD) != null) {
            browserView.forceUpdate();
        }

        count = 0;
        delay = 0;
        close();
    }

    public void checkNow() {
        delay = 0;
        check();
    }
}
