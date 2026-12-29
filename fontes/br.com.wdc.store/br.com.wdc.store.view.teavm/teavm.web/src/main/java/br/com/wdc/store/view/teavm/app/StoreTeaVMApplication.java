package br.com.wdc.store.view.teavm.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import org.teavm.jso.JSBody;
import org.teavm.jso.browser.Window;

import br.com.wdc.framework.api.HttpActionRunner;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.api.security.CryptoProvider;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.RootKeys;
import br.com.wdc.store.presentation.presenter.RootScope;
import br.com.wdc.store.presentation.presenter.open.login.LoginScope;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptScope;
import br.com.wdc.store.view.teavm.commons.interop.Console;
import br.com.wdc.store.view.teavm.infra.BrowserCryptoProvider;
import br.com.wdc.store.view.teavm.infra.BrowserLocalStorage;
import br.com.wdc.store.view.teavm.infra.BrowserSessionStorage;
import br.com.wdc.store.view.teavm.infra.FetchApiTransport;
import br.com.wdc.store.view.teavm.infra.IntentSigner;
import br.com.wdc.store.view.teavm.infra.ScheduledExecutorBrowser;
import br.com.wdc.store.view.teavm.views.AbstractViewTeaVM;
import br.com.wdc.store.view.teavm.views.RootView;
import br.com.wdc.store.view.teavm.views.cart.CartItemView;
import br.com.wdc.store.view.teavm.views.cart.CartView;
import br.com.wdc.store.view.teavm.views.dialog.AlertView;
import br.com.wdc.store.view.teavm.views.dialog.ConfirmView;
import br.com.wdc.store.view.teavm.views.home.HomeView;
import br.com.wdc.store.view.teavm.views.home.ProductsPanelView;
import br.com.wdc.store.view.teavm.views.home.PurchasesPanelView;
import br.com.wdc.store.view.teavm.views.login.LoginView;
import br.com.wdc.store.view.teavm.views.product.ProductView;
import br.com.wdc.store.view.teavm.views.receipt.ReceiptView;

/**
 * {@link StoreApplication} implementation for the browser through TeaVM. Uses Material Web components for the UI and
 * requestAnimationFrame for the render loop.
 */
public class StoreTeaVMApplication extends StoreApplication {

    private static final Log LOG = Log.getLogger(StoreTeaVMApplication.class);

    private final String apiBaseUrl;
    private final List<AbstractViewTeaVM<?>> dirtyViews = new ArrayList<>();
    private final IntentSigner intentSigner;
    private boolean renderScheduled;
    private boolean navigatingFromBrowser;
    /** The address a step back over several entries leaves in the entry it lands on, once its {@code popstate} comes. */
    private String landing;

    /** The view of each scope class: the presenters', the segments', the rows' and the dialogs'. */
    private static final Map<Class<?>, BiFunction<StoreTeaVMApplication, Scope, AbstractViewTeaVM<?>>> VIEWS = new HashMap<>();

    static {
        VIEWS.put(RootScope.class, (app, s) -> new RootView(app, (RootScope) s));
        VIEWS.put(LoginScope.class, (app, s) -> new LoginView(app, (LoginScope) s));
        VIEWS.put(HomeScope.class, (app, s) -> new HomeView(app, (HomeScope) s));
        VIEWS.put(ProductScope.class, (app, s) -> new ProductView(app, (ProductScope) s));
        VIEWS.put(CartScope.class, (app, s) -> new CartView(app, (CartScope) s));
        VIEWS.put(ReceiptScope.class, (app, s) -> new ReceiptView(app, (ReceiptScope) s));
        VIEWS.put(CartScope.CartItemScope.class, (app, s) -> new CartItemView(app, (CartScope.CartItemScope) s));
        VIEWS.put(HomeScope.ProductsPanelScope.class, (app, s) -> new ProductsPanelView(app, (HomeScope.ProductsPanelScope) s));
        VIEWS.put(HomeScope.PurchasesPanelScope.class, (app, s) -> new PurchasesPanelView(app, (HomeScope.PurchasesPanelScope) s));
        VIEWS.put(ConfirmScope.class, (app, s) -> new ConfirmView(app, (ConfirmScope<Message>) s));
        VIEWS.put(AlertScope.class, (app, s) -> new AlertView(app, (AlertScope<Message>) s));
    }

    /** The view of each scope drawn, until it is released. */
    private final Map<Scope, AbstractViewTeaVM<?>> views = new IdentityHashMap<>();

    /**
     * The presenters reach the server through the store's actions, over REST, with a client id of this tab's own. A
     * reload resumes the session with the token the sign-in left in the secure storage.
     */
    public StoreTeaVMApplication(String apiBaseUrl, String shellId) {
        super((session, clientAddress, locale, clock) -> new HttpActionRunner(new FetchApiTransport(apiBaseUrl + "/api"),
                session, locale));
        this.apiBaseUrl = apiBaseUrl;
        // the browser's language and time zone, which every action is told
        this.setClientLocale(new ClientLocale(browserLanguage(), browserTimeZone()));
        this.persistentStore = new BrowserLocalStorage(shellId);

        // Sets up the browser CryptoProvider (before any auth)
        CryptoProvider.BEAN.set(new BrowserCryptoProvider());

        // Generates a random per-session secret for URL signing
        this.intentSigner = new IntentSigner(generateRandomBytes(32));

        // Sets up the browser ScheduledExecutor
        ScheduledExecutor.BEAN.set(new ScheduledExecutorBrowser());

        // Listens to popstate (browser Back/Forward)
        Window.current().addEventListener("popstate", evt -> onPopState());
    }

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    /**
     * Resolve an image path to a full URL. In browser mode (same origin), returns the relative path. In Tauri mode
     * (cross-origin), prepends the API base URL.
     */
    public String resolveImageUrl(String imagePath) {
        if (imagePath == null || imagePath.isEmpty()) {
            return "";
        }
        // If apiBaseUrl is empty or matches current origin, use relative path
        if (apiBaseUrl == null || apiBaseUrl.isEmpty()) {
            return "/" + imagePath;
        }
        return apiBaseUrl + "/" + imagePath;
    }

    @Override
    public String b64Cipher(String text) {
        throw new AssertionError("not implemented");
    }

    /** None: the actions go over HTTP, where the server reads the address. */
    @Override
    public String getClientAddress() {
        return null;
    }

    private final BrowserSessionStorage sessionStore = new BrowserSessionStorage();
    private final BrowserLocalStorage persistentStore;

    @Override
    public ClientStorage clientSessionStore() {
        return sessionStore;
    }

    @Override
    public ClientStorage clientPersistentStore() {
        return persistentStore;
    }

    /**
     * Marks a view as dirty to re-render on the next frame.
     */
    public void markDirty(AbstractViewTeaVM<?> view) {
        if (view.isReleased()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (view.dirtyTimestamp < now) {
            view.dirtyTimestamp = now;
            dirtyViews.add(view);
        }
        scheduleRender();
    }

    // :: Views

    /**
     * The view that draws the scope, made the first time it is asked for: from then on, a change in the scope redraws
     * that view. {@code null} for no scope.
     */
    public AbstractViewTeaVM<?> viewOf(Scope scope) {
        if (scope == null) {
            return null;
        }
        var existing = this.views.get(scope);
        if (existing != null) {
            return existing;
        }
        var factory = VIEWS.get(scope.getClass());
        if (factory == null) {
            throw new IllegalStateException("No view registered for scope " + scope.getClass().getName());
        }
        var made = factory.apply(this, scope);
        this.views.put(scope, made);
        scope.setUpdater(made.updater);
        // The first drawing
        made.update();
        return made;
    }

    /** The view was released: it no longer draws its scope. */
    public void forgetView(AbstractViewTeaVM<?> view) {
        this.views.remove(view.scope(), view);
        this.dirtyViews.remove(view);
    }

    private void scheduleRender() {
        if (!renderScheduled) {
            renderScheduled = true;
            Window.requestAnimationFrame(t -> this.flushDirtyViews());
        }
    }

    /** One paint cycle: the presenters commit their computed state, then the dirty views redraw. */
    private void flushDirtyViews() {
        renderScheduled = false;
        this.commitComputedState();
        List<AbstractViewTeaVM<?>> snapshot = new ArrayList<>(dirtyViews);
        dirtyViews.clear();
        for (AbstractViewTeaVM<?> view : snapshot) {
            try {
                view.redraw();
            } catch (Exception e) {
                Console.error("Render error in " + view.instanceId() + ": " + e.getMessage());
            }
        }
    }

    /**
     * Starts the application: navigates to the address of the page, or to the root, which resumes a remembered sign-in
     * and goes to the home, or to the login.
     * <p>
     * As an action of the application, one at a time with the others: the restore and the first navigation wait on the
     * network, and a click meanwhile waits for them instead of running in the middle of the navigation, whose journal
     * would take its changes for the navigation's own and undo them if the navigation failed.
     */
    public void start() {
        Console.log("StoreTeaVMApplication starting...");
        new Thread(() -> this.runAction(this::restoreAndNavigate)).start();
    }

    private void restoreAndNavigate() {
        // Navigate to the URL hash if present, otherwise to root
        var hash = getLocationHash();
        if (hash != null && hash.startsWith("#") && hash.length() > 1) {
            // On boot the secret is new (F5 generates another one), so strip any old signature
            var location = intentSigner.stripSignature(hash.substring(1));
            try {
                this.flip(location);
            } catch (Exception e) {
                LOG.warn("Failed to navigate to hash '" + location + "': " + e.getMessage());
                new RootKeys(this).flip();
            }
        } else {
            // Tauri native: the WebView starts without a hash — restores the last saved intent.
            // In the browser this only happens on the first visit; in that case savedIntent is null.
            var savedIntent = persistentStore.get("session.intent");
            if (savedIntent != null && !savedIntent.isBlank() && !savedIntent.startsWith("login")) {
                try {
                    this.flip(savedIntent);
                } catch (Exception e) {
                    LOG.warn("Failed to restore intent '" + savedIntent + "': " + e.getMessage());
                    new RootKeys(this).flip();
                }
            } else {
                new RootKeys(this).flip();
            }
        }
    }

    @Override
    public void updateHistory() {
        // The host draws the root presenter's scope; each view asks for the views of the scopes it holds
        var rootPresenter = this.getRootPresenter();
        if (rootPresenter != null) {
            this.viewOf(rootPresenter.scope);
        }

        // Mark all active views as dirty for UI refresh
        for (var view : new ArrayList<>(this.views.values())) {
            this.markDirty(view);
        }

        // Sync browser URL hash with signed intent
        try {
            // the mark is taken with this address, whether it changed or not
            var replace = this.takeHistoryReplacement();
            var intent = this.newIntent();
            var intentStr = intent.toString();
            if (intentStr.equals(this.getFragment())) {
                // Every action republishes the address; only a change becomes a history entry
                return;
            }
            this.setFragment(intentStr);
            if (!navigatingFromBrowser) {
                var signedUrl = intentSigner.sign(intentStr);
                if (replace != null) {
                    // in the place of the current entry and of the entries before it under the place the application
                    // named, or back to the entry before them when it is that address
                    var landing = replaceStateOrBack("#" + signedUrl, String.join("\n", replace.placesUnder()));
                    this.landing = landing.isEmpty() ? null : landing;
                } else {
                    pushState("#" + signedUrl);
                }
                // Persists the intent for restoration on the next launch (Tauri native).
                // In the browser the hash already covers this; here it is redundant but harmless.
                if (!intentStr.isBlank() && !intentStr.startsWith("login")) {
                    persistentStore.set("session.intent", intentStr);
                }
            }
        } catch (Exception e) {
            LOG.error("Failed to push browser history state: " + e.getMessage());
        }
    }

    private void onPopState() {
        if (this.landing != null) {
            // the page's own step back over the entries an address took the place of: the address goes in the entry it
            // came to, and the application is there already
            replaceState(this.landing);
            this.landing = null;
            return;
        }
        var hash = getLocationHash();
        if (hash == null || hash.isEmpty()) {
            return;
        }
        if (hash.startsWith("#")) {
            hash = hash.substring(1);
        }
        if (hash.isEmpty()) {
            return;
        }

        // Checks the signature - rejects tampered URLs and restores the legitimate hash
        if (!intentSigner.verify(hash)) {
            LOG.warn("Invalid URL signature, restoring current state: " + hash);
            pushState("#" + intentSigner.sign(this.getFragment()));
            return;
        }

        var location = intentSigner.stripSignature(hash);
        if (location.equals(this.getFragment())) {
            // the page's own step back (replaceStateOrBack): the application is there already
            return;
        }
        // one action at a time: Back during a slow action waits for it, instead of navigating under it
        new Thread(() -> this.runAction(() -> {
            this.navigatingFromBrowser = true;
            try {
                this.flip(location);
            } catch (Exception e) {
                LOG.error("Failed to handle browser navigation to: " + location + " - " + e.getMessage());
            } finally {
                this.navigatingFromBrowser = false;
            }
        })).start();
    }

    /** A new entry at {@code url}, which keeps the addresses of the entries before it, the last 32. */
    @JSBody(params = "url", script = ""
            + "var state = history.state;"
            + " var trail = state && Array.isArray(state.trail) ? state.trail : [];"
            + " history.pushState({ trail: trail.concat([location.hash]).slice(-32) }, '', url);")
    private static native void pushState(String url);

    @JSBody(params = "url", script = "history.replaceState(history.state, '', url);")
    private static native void replaceState(String url);

    /**
     * {@code url} in the place of the current entry and of the entries just before it whose place (the text before the
     * {@code ?}) is one of {@code places} (joined by line breaks; none for the current entry alone): back to the entry
     * before them when it is {@code url}, else to the earliest of them. Answers the address its {@code popstate} must
     * write in the entry it lands on; {@code ""} for none.
     */
    @JSBody(params = { "url", "places" }, script = ""
            + "var state = history.state;"
            + " var trail = state && Array.isArray(state.trail) ? state.trail : [];"
            + " var under = places ? places.split('\\n') : [];"
            + " var n = 0;"
            + " var placeOf = function (hash) { return hash.replace(/^#/, '').split('?')[0]; };"
            + " while (n < trail.length && under.indexOf(placeOf(trail[trail.length - 1 - n])) >= 0) { n++; }"
            + " if (trail[trail.length - 1 - n] === url) { history.go(-(n + 1)); return ''; }"
            + " if (n > 0) { history.go(-n); return url; }"
            + " history.replaceState(state, '', url); return '';")
    private static native String replaceStateOrBack(String url, String places);

    @JSBody(params = {}, script = "return window.location.hash || '';")
    private static native String getLocationHash();

    @JSBody(params = "length", script = "var arr = new Uint8Array(length); crypto.getRandomValues(arr); return Array.from(arr);")
    private static native int[] cryptoRandomValues(int length);

    private static byte[] generateRandomBytes(int length) {
        int[] values = cryptoRandomValues(length);
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }

    @JSBody(params = {}, script = "return (typeof navigator !== 'undefined' && navigator.language) || null;")
    private static native String browserLanguage();

    @JSBody(params = {}, script = ""
            + "try { return Intl.DateTimeFormat().resolvedOptions().timeZone || null; }"
            + " catch (e) { return null; }")
    private static native String browserTimeZone();
}
