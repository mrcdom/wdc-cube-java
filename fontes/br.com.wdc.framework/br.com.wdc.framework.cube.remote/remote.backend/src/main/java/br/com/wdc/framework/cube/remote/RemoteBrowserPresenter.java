package br.com.wdc.framework.cube.remote;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.AbstractPresenter;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.FormParam;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;

/**
 * Generic browser presenter: represents the top-level browser view that wraps the application's root presenter
 * content.
 * <p>
 * Handles: alert dialogs, navigation start, history changes, keep-alive. Its view is the client's entry point, with
 * the one instance id every client knows ({@link #BROWSER_VSID}); its scope holds the root presenter's scope, whose
 * view is made when the browser's scope is written.
 */
public class RemoteBrowserPresenter extends AbstractPresenter<CubeApplication, RemoteBrowserPresenter.BrowserScope> {

    /** The alert of an unexpected error; its argument, when present, is the cause's message. */
    public static final int ALERT_UNEXPECTED_ERROR = -1;


    private static final Log LOG = Log.getLogger(RemoteBrowserPresenter.class);

    public static class BrowserScope extends Scope {

        public static final String CLASS_ID = "7b32e816a191";

        /** The alert on screen, or none: the client turns its id and arguments into its text. */
        public final Prop<BrowserAlert> alertMessage = prop("alertMessage");
        /** The root presenter's scope. */
        public final Prop<Scope> content = prop("content");

        public final Event onAlertOk = event(1);
        public final Event onKeepAlive = event(2);
        public final EventOf<String> onStart = eventOf(-1, FormParam.asString("p.path"));
        public final EventOf<String> onHistoryChanged = eventOf(-2, FormParam.asString("p.path"));

    }

    /** An alert of the browser tab: the client turns {@code id} and {@code args} into its text (-1 = unexpected error). */
    public record BrowserAlert(int id, List<String> args) {

        public BrowserAlert {
            args = List.copyOf(args);
        }
    }

    /** The browser view's instance id: fixed, the first thing a client talks to. */
    public static final String BROWSER_VSID = BrowserScope.CLASS_ID + ":0";

    public final RemoteApplication remoteApp;

    private final RemoteViewImpl view;
    private ThrowingRunnable alertAction = ThrowingRunnable.noop();

    /** @param app the remote application, which is also the {@link CubeApplication} */
    public RemoteBrowserPresenter(RemoteApplication app) {
        super((CubeApplication) app, new BrowserScope());
        this.remoteApp = app;

        this.scope.onAlertOk.bind(this::onAlertOk);
        this.scope.onKeepAlive.bindUnguarded(this::onKeepAlive);
        this.scope.onStart.bind(this::onStart);
        this.scope.onHistoryChanged.bind(this::onHistoryChanged);

        // The entry point: drawn by its own view, with the fixed id, not through the catalog
        this.view = new RemoteViewImpl(app, this.scope, BrowserScope.CLASS_ID, BROWSER_VSID);
    }

    /**
     * The browser's content is the root presenter's scope, set once it is there: the root is on every path, and every
     * navigation keeps it, so its scope never changes after.
     */
    @Override
    public void commitComputedState() {
        if (this.scope.content.get() != null) {
            return;
        }
        var rootPresenter = this.remoteApp.getRootPresenter();
        if (rootPresenter != null) {
            this.scope.content.set(rootPresenter.scope());
        }
    }

    /** Lets go of the client's views: the browser's, and with it every view it refers to. */
    @Override
    public void release() {
        this.view.release();
    }

    public RemoteViewImpl getView() {
        return view;
    }

    // :: Alerts

    /**
     * Shows the client an unexpected error: alert {@code -1}, with the cause's message as its only argument when there
     * is one. The client words the alert in its user's language; the cause's message goes as the server has it. What
     * failed ({@code msg}) and the stack trace stay in the server's log.
     */
    public void alertUnexpectedError(Log log, String msg, Throwable cause) {
        var causeMessage = cause != null ? cause.getMessage() : null;
        var logged = StringUtils.isBlank(msg) ? "Unexpected error" : msg;
        if (cause != null) {
            log.error(logged, cause);
        } else {
            log.error(logged);
        }

        if (StringUtils.isBlank(causeMessage)) {
            this.alert(ThrowingRunnable.noop(), ALERT_UNEXPECTED_ERROR);
        } else {
            this.alert(ThrowingRunnable.noop(), ALERT_UNEXPECTED_ERROR, causeMessage);
        }
    }

    public void alert(ThrowingRunnable action, int code, Object... args) {
        var oldAlertAction = this.alertAction;
        this.alertAction = () -> {
            oldAlertAction.runThrows();
            action.runThrows();
        };

        var alertArgs = new ArrayList<String>(args != null ? args.length : 0);
        if (args != null) {
            for (Object arg : args) {
                alertArgs.add(arg != null ? String.valueOf(arg) : ""); // a null argument shows as nothing
            }
        }
        var alert = new BrowserAlert(code, alertArgs);
        if (alert.equals(this.scope.alertMessage.get())) {
            // the same alert again is still a new alert
            this.scope.alertMessage.touch();
        } else {
            this.scope.alertMessage.set(alert);
        }
    }

    // :: Events

    private void onAlertOk() throws Exception {
        try {
            this.scope.alertMessage.set(null);
            this.alertAction.runThrows();
        } finally {
            this.alertAction = ThrowingRunnable.noop();
        }
    }

    private void onKeepAlive() {
        this.remoteApp.extendLife();
    }

    /**
     * A start that fails shows the alert of an unexpected error, as a failed event does: the navigation was already
     * undone, and the page still draws what it has, the root and the alert.
     */
    private void onStart(String path) {
        try {
            this.remoteApp.safeGo(path);
        } catch (RuntimeException caught) {
            this.app.alertUnexpectedError(LOG, "The page's start failed", caught);
        } finally {
            this.remoteApp.updateAllViews();
        }
    }

    /** A move of the browser's history: a failure reaches the event's guard, which shows the alert. */
    private void onHistoryChanged(String path) {
        this.remoteApp.safeGo(path);
    }
}
