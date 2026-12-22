package br.com.wdc.framework.cube.remote.bridge.teavm;

import br.com.wdc.framework.cube.remote.bridge.teavm.interop.Timers;

/**
 * Controls reconnection with exponential backoff. The count of attempts goes back to zero only once the host answers
 * a message after the handshake ({@link #reset}): a socket that opens, or a handshake answered, does not prove the
 * session works, and a session the host cannot make closes right after them (1011), to be tried again later.
 */
public class ReconnectController {

    private final ScopeCoordinator app;

    int count = 0;
    int reconnectHandler = 0;
    int delay = 0;
    String cause = "";

    public ReconnectController(ScopeCoordinator app) {
        this.app = app;
    }

    /** The session's WebSocket address; read when a connection opens, once the session id is known. */
    String url() {
        return app.getBaseWebSocketUrl() + "/dispatcher/" + app.id;
    }

    public void close() {
        if (reconnectHandler != 0) {
            Timers.clearInterval(reconnectHandler);
            reconnectHandler = 0;
        }
    }

    public void reconnect(String cause) {
        this.count++;
        this.delay = Math.min(2000 * this.count, 120000);
        this.cause = cause;

        var bvScope = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (bvScope != null) {
            var values = bvScope.getValues();
            values.put("error.cause", cause);
            values.put("error.numAttempt", count);
            values.put("error.delay", delay);
            bvScope.forceUpdate();
        }

        if (reconnectHandler == 0) {
            reconnectHandler = Timers.setInterval((Timers.TimerCallback) this::check, 1000);
        }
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

        var values = bvScope.getValues();
        values.put("error.cause", cause);
        values.put("error.numAttempt", count);
        values.put("error.delay", delay);

        if (delay > 0) {
            delay -= 1000;
            if (delay < 0) delay = 0;
        }

        bvScope.forceUpdate();

        if (delay <= 0) {
            Timers.setTimeout((Timers.TimerCallback) app::assureContextExchangerIsConnected, 16);
        }
    }

    /**
     * A connection is open: the countdown stops and the attempt is no longer shown, but the count stays, so a session
     * the host closes again right away is tried again after a longer wait.
     */
    void pause() {
        var browserView = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (browserView != null) {
            var values = browserView.getValues();
            values.remove("error.cause");
            values.remove("error.numAttempt");
            values.remove("error.delay");
            browserView.forceUpdate();
        }
        delay = 0;
        if (reconnectHandler != 0) {
            Timers.clearInterval(reconnectHandler);
            reconnectHandler = 0;
        }
    }

    /** The host answered on this connection: the session works, and the count of attempts starts over. */
    public void reset() {
        var browserView = app.viewMap.get(ScopeCoordinator.BROWSER_VSID);
        if (browserView != null) {
            var values = browserView.getValues();
            values.remove("error.cause");
            values.remove("error.numAttempt");
            values.remove("error.delay");
            browserView.forceUpdate();
        }

        count = 0;
        delay = 0;
        cause = "";

        if (reconnectHandler != 0) {
            Timers.clearInterval(reconnectHandler);
            reconnectHandler = 0;
        }
    }

    public void checkNow() {
        delay = 0;
        check();
    }
}
