package br.com.wdc.store.view.remote.shell.teavm.bridge;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.teavm.jso.JSBody;
import org.teavm.jso.dom.events.Event;
import org.teavm.jso.dom.events.EventListener;
import org.teavm.jso.dom.html.HTMLDocument;
import org.teavm.jso.dom.html.HTMLElement;

import br.com.wdc.framework.cube.ScopeError;
import br.com.wdc.framework.cube.remote.bridge.teavm.RemoteView;
import br.com.wdc.framework.cube.remote.bridge.teavm.ScopeCoordinator;
import br.com.wdc.framework.cube.remote.bridge.teavm.SecretValue;
import br.com.wdc.framework.cube.remote.bridge.teavm.ViewBinding;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.JsRunnable;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.view.remote.shell.teavm.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.teavm.contract.br.com.wdc.framework.cube.ScopeErrorContract;
import br.com.wdc.store.view.remote.shell.teavm.contract.br.com.wdc.store.i18n.MessageContract;
import br.com.wdc.store.view.teavm.commons.I18n;
import br.com.wdc.store.view.teavm.commons.VDom;
import br.com.wdc.store.view.teavm.commons.VNode;

/**
 * Base class for all remote views using Virtual DOM rendering.
 * <p>
 * Unlike the local TeaVM views that read their scopes directly from presenters,
 * remote views receive their scope from the server via {@link ViewBinding} (JSON map).
 * The rendering uses the same VDom/Swc infrastructure.
 */
public abstract class AbstractRemoteView implements RemoteView {

    private final String vsid;
    private final HTMLElement element;
    private VNode prevTree;
    private boolean updateScheduled = false;

    /** Where this view's events go: the generated senders of the view contract write to it. */
    protected final ViewContract.EventSink sink = new Sink();

    // Listener memoization: stable references across renders
    private Map<String, EventListener<? extends Event>> listenerCache = new HashMap<>();
    private Set<String> usedKeys = new HashSet<>();

    protected AbstractRemoteView(String vsid) {
        this.vsid = vsid;
        this.element = HTMLDocument.current().createElement("div");
    }

    protected AbstractRemoteView(String vsid, String tag) {
        this.vsid = vsid;
        this.element = HTMLDocument.current().createElement(tag);
    }

    public String getVsid() {
        return vsid;
    }

    public HTMLElement getElement() {
        return element;
    }

    /**
     * Guarantees that {@link #doUpdate()} will run on the next animation frame.
     * Multiple calls coalesce into a single doUpdate execution.
     * The scheduling flag resets before doUpdate runs, so exceptions
     * do not prevent future retries.
     */
    public void forceUpdate() {
        if (!updateScheduled) {
            updateScheduled = true;
            scheduleAnimationFrame((JsRunnable) () -> {
                updateScheduled = false;
                doUpdate();
            });
        }
    }

    /**
     * Render cycle: diffs and patches the DOM.
     * Also performs listener cache cleanup (removes entries not used this cycle).
     */
    public void doUpdate() {
        usedKeys.clear();
        var nextTree = render();
        // Remove listeners not referenced in this render
        listenerCache.keySet().retainAll(usedKeys);
        prevTree = VDom.patch(element, prevTree, nextTree);
    }

    /**
     * Subclasses implement this to describe the view tree based on the current scope.
     */
    protected abstract VNode render();

    // -- Listener memoization --

    /**
     * Returns a stable event listener for the given key.
     * If the key was seen before, returns the cached instance (same reference = no DOM re-registration).
     * If the key is new, stores and returns the provided listener.
     * Listeners not referenced during a render cycle are automatically removed.
     */
    @SuppressWarnings("unchecked")
    protected <T extends Event> EventListener<T> useCallback(String key, EventListener<T> listener) {
        usedKeys.add(key);
        return (EventListener<T>) listenerCache.computeIfAbsent(key, k -> listener);
    }

    // -- Helpers --

    protected ViewBinding scope() {
        ViewBinding scope = ScopeCoordinator.INSTANCE.getViewScope(vsid);
        if (scope == null) {
            scope = new ViewBinding(vsid);
            scope.setForceUpdate(this::forceUpdate);
        }
        return scope;
    }

    /** The message as the views show it; {@code null} for none. */
    protected static Message message(MessageContract wire) {
        return wire != null ? I18n.message(wire.json()) : null;
    }

    /** The error as the views show it; {@code null} when there is none. */
    protected static ScopeError<Message> error(ScopeErrorContract wire) {
        return wire != null ? new ScopeError<>(wire.code(), message(wire.message())) : null;
    }

    protected void submit(int eventId) {
        ScopeCoordinator.INSTANCE.submit(vsid, eventId);
    }

    protected HTMLElement getChildViewElement(String childVsid) {
        return ScopeCoordinator.INSTANCE.getViewElement(childVsid);
    }

    /**
     * The event sink over the coordinator: each value of the form goes in a form field of this view, a secret ciphered
     * with the key of the connection it goes on, and the event is submitted.
     */
    private final class Sink implements ViewContract.EventSink {

        @Override
        public void send(int code, Map<String, Object> form) {
            putForm(form);
            submit(code);
        }

        @Override
        public void sendSilent(int code, Map<String, Object> form) {
            putForm(form);
            ScopeCoordinator.INSTANCE.submitSilent(vsid, code);
        }

        /** In this view's scope, with no redraw: the component shows it already. */
        @Override
        public void state(String field, Object value) {
            ScopeCoordinator.INSTANCE.setScopeField(vsid, field, value);
        }

        /** Kept by the coordinator, with this view's form, for the page's next event. */
        @Override
        public void keep(Map<String, Object> form) {
            putForm(form);
        }

        private void putForm(Map<String, Object> form) {
            for (var entry : form.entrySet()) {
                ScopeCoordinator.INSTANCE.setFormField(vsid, entry.getKey(), entry.getValue());
            }
        }

        @Override
        public Object secret(String clearText) {
            return new SecretValue(clearText);
        }

        /** The browser's files ({@code File} objects), kept by the coordinator until the host reads them. */
        @Override
        public List<Map<String, Object>> chooseFiles(List<?> files) {
            return ScopeCoordinator.INSTANCE.chooseFiles(files);
        }
    }

    @JSBody(params = {"callback"}, script = "requestAnimationFrame(callback);")
    private static native void scheduleAnimationFrame(JsRunnable callback);
}
