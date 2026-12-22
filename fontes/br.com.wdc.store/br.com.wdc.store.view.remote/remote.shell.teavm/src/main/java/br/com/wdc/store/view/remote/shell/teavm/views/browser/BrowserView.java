package br.com.wdc.store.view.remote.shell.teavm.views.browser;

import static br.com.wdc.store.view.teavm.commons.VNode.div;
import static br.com.wdc.store.view.teavm.commons.VNode.slot;
import static br.com.wdc.store.view.teavm.commons.VNode.span;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.teavm.jso.JSBody;
import org.teavm.jso.dom.html.HTMLDocument;

import br.com.wdc.framework.cube.remote.bridge.teavm.ReconnectController;
import br.com.wdc.framework.cube.remote.bridge.teavm.ScopeCoordinator;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.teavm.bridge.AbstractRemoteView;
import br.com.wdc.store.view.teavm.commons.I18n;
import br.com.wdc.store.view.teavm.commons.SelUtility;
import br.com.wdc.store.view.teavm.commons.VNode;

/**
 * Browser-level view: manages global submitting indicator and hosts the root view. Equivalent to BrowserView.tsx in
 * remote.shell.react.
 */
public class BrowserView extends AbstractRemoteView {

    public static final String VIEW_ID = ScopeCoordinator.BROWSER_VID;

    // :: Events (codes of the browser's actions on the host)
    private static final int ON_ALERT_OK = ScopeCoordinator.ON_ALERT_OK;

    @SuppressWarnings({"java:S1214", "static-access"})
    private interface Sel extends SelUtility {
        SelUtility u = SelUtility.INSTANCE;

        String HIDDEN = u.HIDDEN;
        String HOST = "browser-host";
        String CONTAINER = "browser-container";
        String LOADING_BAR = "browser-loading-bar";
        String CONTENT = "browser-content";
    }

    private boolean appended;

    public BrowserView(String vsid) {
        super(vsid);
        getElement().setAttribute("class", Sel.HOST);
    }

    @Override
    public void doUpdate() {
        super.doUpdate();
        if (!appended) {
            removeLoadingScreen();
            HTMLDocument.current().getBody().appendChild(getElement());
            appended = true;
        }
    }

    @JSBody(params = {}, script = "var el = document.getElementById('loading'); if (el) el.remove();")
    private static native void removeLoadingScreen();

    @Override
    protected VNode render() {
        var scope = scope();
        var contentVsid = scope.getString("contentViewId");
        var contentEl = getChildViewElement(contentVsid);
        boolean submitting = ScopeCoordinator.INSTANCE.isSubmitting()
                || scope.getBoolean("submitting");

        var attempt = scope.getMap(ReconnectController.ERROR_FIELD);
        var alert = scope.getMap("alertMessage");

        // @formatter:off
        return div(Sel.CONTAINER).children(
          div(submitting ? Sel.LOADING_BAR : Sel.HIDDEN),
          !attempt.isEmpty() ? renderConnectionAlert(attempt.get("delay") instanceof Number n ? n.intValue() : 0) : null,
          !alert.isEmpty() ? renderAlert(alertText(alert)) : null,
          slot(Sel.CONTENT, contentEl));
        // @formatter:on
    }

    /** The host's alert of an unexpected error; its argument, when present, is the cause's message. */
    private static final int ALERT_UNEXPECTED_ERROR = -1;

    /**
     * The text of the browser's alert ({@code alertMessage}: {@code {"id", "args"}}). A page that stopped — the host
     * refused its protocol version, it can't secure the session, or another tab took its session over — shows the
     * bridge's own alert, whose text is its argument; otherwise it is the host's.
     */
    private static String alertText(Map<String, Object> alert) {
        var args = alertArgs(alert.get("args"));
        var first = args.isEmpty() || args.get(0).isEmpty() ? null : args.get(0);
        if (ScopeCoordinator.INSTANCE.isOutdated()) {
            return first != null ? first : I18n.text(StoreMessages.CONNECTION_OUTDATED_PAGE);
        }
        int code = alert.get("id") instanceof Number n ? n.intValue() : 0;
        if (code == ALERT_UNEXPECTED_ERROR) {
            return first != null
                    ? I18n.text(StoreMessages.ERROR_UNEXPECTED_WITH_CAUSE, "cause", first)
                    : I18n.text(StoreMessages.ERROR_UNEXPECTED);
        }
        // an application's own alert brings its text as its first argument
        return first != null ? first : I18n.text(StoreMessages.ERROR_UNEXPECTED);
    }

    /**
     * The browser's alert: shown whenever the scope carrying it arrives, until its OK, which tells the host (its alert
     * action may run then) — or, on a page that stopped, reloads the page.
     */
    private VNode renderAlert(String message) {
        // @formatter:off
        return div("alert-error").style("margin:16px").children(
          div().style("flex:1").children(
            div("font-bold text-sm").style("color:var(--app-error-text)").text(I18n.text(StoreMessages.ALERT_TITLE)),
            span("text-sm").style("color:var(--app-error-text)").text(message)),
          span("text-sm font-medium cursor-pointer ml-4")
            .style("color:var(--app-accent)")
            .text(I18n.text(StoreMessages.ALERT_OK))
            .on("click", useCallback("alertOk", e -> submit(ON_ALERT_OK))));
        // @formatter:on
    }

    private static List<String> alertArgs(Object value) {
        var args = new ArrayList<String>();
        if (value instanceof List<?> list) {
            for (var item : list) {
                args.add(String.valueOf(item));
            }
        }
        return args;
    }

    private VNode renderConnectionAlert(int delay) {
        String timeText;
        boolean showRetry;
        if (delay > 0) {
            int seconds = delay / 1000;
            int minutes = 0;
            if (seconds > 60) {
                minutes = seconds / 60;
                seconds = seconds - minutes * 60;
            }
            timeText = minutes > 0
                    ? I18n.text(StoreMessages.CONNECTION_RECONNECTING_IN_MINUTES, "minutes", String.valueOf(minutes), "seconds",
                            String.valueOf(seconds))
                    : I18n.text(StoreMessages.CONNECTION_RECONNECTING_IN_SECONDS, "seconds", String.valueOf(seconds));
            showRetry = true;
        } else {
            timeText = I18n.text(StoreMessages.CONNECTION_RECONNECTING_NOW);
            showRetry = false;
        }

        var alert = div("alert-error")
                .style("display:inline-flex;border-radius:0 0 8px 8px;padding:6px 12px;margin:0")
                .children(
                        span("font-bold text-sm").style("color:var(--app-error-text)").text(I18n.text(StoreMessages.CONNECTION_NOT_CONNECTED) + " "),
                        span("text-sm").style("color:var(--app-error-text)").text(timeText));

        if (showRetry) {
            alert.children(
                    span("text-sm font-medium cursor-pointer ml-4")
                            .style("color:var(--app-accent);text-decoration:underline")
                            .text(I18n.text(StoreMessages.CONNECTION_RETRY_NOW))
                            .on("click", e -> ScopeCoordinator.INSTANCE.reconnectController.checkNow()));
        }

        return div().style("text-align:center").children(alert);
    }
}
