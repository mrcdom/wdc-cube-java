package br.com.wdc.store.view.remote.shell.cn1.bridge;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.codename1.components.ToastBar;
import com.codename1.ui.Container;

import br.com.wdc.store.view.remote.shell.cn1.StoreCn1RemoteApp;
import br.com.wdc.store.view.remote.shell.cn1.contract.ViewContract.EventSink;
import br.com.wdc.store.view.remote.shell.cn1.contract.br.com.wdc.framework.cube.ScopeErrorContract;
import br.com.wdc.store.view.remote.shell.cn1.contract.br.com.wdc.store.i18n.MessageContract;
import br.com.wdc.store.view.remote.shell.cn1.i18n.Texts;

/**
 * Base of a shell view (one per vsid), in the <b>non-reactive</b> pattern ({@code AbstractViewVaadin}
 * style): the widgets are built <b>once</b> in {@link #build()} and {@link #doUpdate()} <b>mutates</b>
 * the widgets from the scope — it never rebuilds the tree.
 *
 * <p>
 * Being a <b>remote</b> shell, the scope comes from the bridge as JSON ({@link #scope()}, read through the
 * {@code State} that its generated {@code <Scope>Contract} holds) and events go through the bridge by the
 * scope's generated emitter, built over {@link #sink}. Parent views mount children by vsid via {@code Slot} (passing
 * {@link #childElement(String)}).
 * </p>
 */
public abstract class AbstractCn1View {

    protected final String vsid;
    protected final BridgeSession session;
    protected final StoreCn1RemoteApp app;

    /**
     * Where the generated emitters put this view's events: the bridge, a ciphered value as a {@link SecretValue} that
     * the bridge ciphers with the key of the connection the message goes out on.
     */
    protected final EventSink sink = new EventSink() {

        @Override
        public void send(int code, Map<String, Object> form) {
            session.submit(vsid, code, form);
        }

        /** The shell shows no busy state: it goes as any other. */
        @Override
        public void sendSilent(int code, Map<String, Object> form) {
            send(code, form);
        }

        @Override
        public void keep(Map<String, Object> form) {
            session.keep(vsid, form);
        }

        /** In this view's scope, with no redraw: the component shows it already. */
        @Override
        public void state(String field, Object value) {
            session.setScopeField(vsid, field, value);
        }

        @Override
        public Object secret(String clearText) {
            return new SecretValue(clearText);
        }

        /** Each a {@link Cn1ClientFiles.Chosen}, kept by the session until the host reads it. */
        @Override
        public List<Map<String, Object>> chooseFiles(List<?> files) {
            return session.chooseFiles(files);
        }
    };

    private Container element;
    private boolean built;

    protected AbstractCn1View(String vsid, BridgeSession session, StoreCn1RemoteApp app) {
        this.vsid = vsid;
        this.session = session;
        this.app = app;
    }

    public final String vsid() {
        return vsid;
    }

    /** Root component — built once (lazily) and already synced. */
    public final Container getElement() {
        if (!built) {
            built = true;
            element = build();
            doUpdate();
        }
        return element;
    }

    /** Element already built, or {@code null} if not yet — does not trigger the build (used on disposal). */
    public final Container peekElement() {
        return element;
    }

    /** Creates the widget tree a single time. */
    protected abstract Container build();

    /** Syncs the widgets from the current scope (mutates, does not rebuild). */
    public abstract void doUpdate();

    /**
     * Called once when the app lets go of the view: undoes what the view hooked outside its own tree (listeners on
     * the form, timers). Does nothing by default.
     */
    public void dispose() {
        // NOOP
    }

    /** Schedules a re-render of this view (single primitive; same as the SWT shell's {@code markDirty}). */
    public void update() {
        app.markDirty(this);
    }

    protected Map<String, Object> scope() {
        Map<String, Object> s = session.scope(vsid);
        return s != null ? s : Collections.emptyMap();
    }

    /** The presenter's message last shown by {@link #showError(ScopeErrorContract)}, so that a redraw does not show it again. */
    private String shownError = "";

    /** The text of a presenter message ({@code {"key", "args"}} on the wire), in the UI language; empty when there is none. */
    protected static String textOf(MessageContract message) {
        return Texts.message(message != null ? message.json() : null);
    }

    /** The message of the presenter's error ({@code {"code", "message"}} on the wire), in the UI language; empty when there is none. */
    protected static String errorMessageOf(ScopeErrorContract error) {
        return error != null ? textOf(error.message()) : "";
    }

    /**
     * Shows the presenter's error ({@code error}, {@code {"code", "message"}} on the wire, the message {@code {"key", "args"}})
     * as a toast, in the UI language: once per message, again after the presenter clears it.
     */
    protected void showError(ScopeErrorContract error) {
        String message = errorMessageOf(error);
        if (!message.isEmpty() && !message.equals(shownError)) {
            ToastBar.showErrorMessage(message);
        }
        shownError = message;
    }

    /** Child view (created on demand via the app), or {@code null}. */
    protected AbstractCn1View childView(String childVsid) {
        return app.viewFor(childVsid);
    }

    /** Element of the {@code childVsid} child view (created on demand), or {@code null}. Mount it in a {@code Slot}. */
    protected Container childElement(String childVsid) {
        AbstractCn1View v = childView(childVsid);
        return v != null ? v.getElement() : null;
    }

    /**
     * Syncs a list of items with a list of item views, <b>reusing</b> the item views
     * (grows/shrinks/updates) — equivalent to Vaadin's {@code syncListSlot}.

     */
    protected <T, V extends AbstractItemCn1View<T>> void syncList(Container container, List<T> items,
            List<V> viewList, Supplier<V> factory) {
        int n = items != null ? items.size() : 0;
        while (viewList.size() < n) {
            V v = factory.get();
            viewList.add(v);
            container.add(v.getElement());
        }
        for (int i = viewList.size() - 1; i >= n; i--) {
            V v = viewList.remove(i);
            container.removeComponent(v.getElement());
        }
        for (int i = 0; i < n; i++) {
            viewList.get(i).setState(items.get(i));
        }
    }
}
