package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.teavm.jso.JSObject;
import org.teavm.jso.dom.html.HTMLElement;

import br.com.wdc.framework.commons.locale.ClientLocale;

/**
 * Core coordinator that manages:
 * <ul>
 * <li>WebSocket connection to remote.host (via FlushRequestContext)</li>
 * <li>Reconnection with exponential backoff (via ReconnectController)</li>
 * <li>View garbage collection (via ViewGarbageCollector)</li>
 * <li>View factory registry (viewId → view constructor)</li>
 * <li>Scope distribution (vsid → ViewBinding)</li>
 * <li>Form field collection and event submission</li>
 * <li>The page's address and history</li>
 * </ul>
 * What it asks of the page goes through its {@link Browser}: on the JVM, a test runs it with one of its own.
 */
public class ScopeCoordinator {

    public static ScopeCoordinator INSTANCE;

    /**
     * Configures and creates the singleton. Must be called once by the shell
     * before any other use, passing the sync namespace (e.g. {@code "~rt:"}).
     */
    public static void configure(String syncNamespace) {
        // syncNamespace (e.g. '~rt:') qualifies keys for WebSocket sync and isolates
        // the shell's data from other shells on the same origin.
        EncryptedLocalStorage.configure(syncNamespace);
        INSTANCE = new ScopeCoordinator(new JsBrowser(), syncNamespace,
                new ClientStorage.SessionStorageClientStorage(syncNamespace, () -> EncryptedLocalStorage.INSTANCE),
                new ClientStorage.LocalStorageClientStorage(syncNamespace, () -> EncryptedLocalStorage.INSTANCE));
    }

    public static final String BROWSER_VID = "7b32e816a191";
    public static final String BROWSER_VSID = BROWSER_VID + ":0";

    /** The browser view's code of the alert's OK: on a stopped page, it reloads the page. */
    public static final int ON_ALERT_OK = 1;

    /** The default text of the alert of a page the host refused the protocol version of. */
    public static final String OUTDATED_MESSAGE = "This page is out of date. Reload it to continue.";
    /** The default text of the alert of a page with no cryptography: a page served on plain HTTP. */
    public static final String INSECURE_MESSAGE = "This page needs a secure connection (HTTPS) to work.";
    /** The default text of the alert of a page whose session another connection took over (close code 4004). */
    public static final String TAKEN_OVER_MESSAGE =
            "This page was opened in another tab or window. Reload it to continue here.";

    /** The id of the alerts this client shows of its own ({@code alertMessage.id}). */
    static final int CLIENT_ALERT = -1;

    /** Marks, in the tab, a reload for a refused session (4001), until a handshake is answered. */
    static final String RELOADED_FOR_4001 = "app_reloaded_for_session"; // one of ClientStorage.BRIDGE_SESSION_KEYS
    /** The tab's session id. */
    static final String SESSION_ID_KEY = "app_id"; // one of ClientStorage.BRIDGE_SESSION_KEYS

    /** The bridge's own key, in {@code localStorage}, of the last address visited (a native shell restores it). */
    private final String intentKey;

    // -- Public fields --

    /** The session id: the tab's, kept in its session storage; empty until the host gives a tab with none its own. */
    public String id;
    public final Map<String, ViewBinding> viewMap = new LinkedHashMap<>();
    public boolean isConnected = false;
    public String path = "";

    /** What the user is told when the host refused this page's protocol version; the OK reloads the page. */
    public String outdatedMessage = OUTDATED_MESSAGE;
    /** What the user is told when the page has no cryptography (plain HTTP); the OK reloads the page. */
    public String insecureMessage = INSECURE_MESSAGE;
    /** What the user is told when another connection took the session over; the OK reloads the page. */
    public String takenOverMessage = TAKEN_OVER_MESSAGE;
    /** The language and time zone the page tells the host, read before each message; by default the browser's. */
    public Supplier<ClientLocale> locale;

    /** Session-scoped storage: the tab's ({@code sessionStorage}), survives a reload. */
    public final ClientStorage sessionStorage;
    /** Persistent-scoped storage: backed by localStorage, survives page reload. */
    public final ClientStorage persistentStorage;

    final Browser browser;
    final DataSecurity dataSecurity;
    public final FlushRequestContext contextExchanger;
    public final ReconnectController reconnectController;
    public final ViewGarbageCollector viewGarbageCollector;
    /** The files the user chose, until the host reads them. */
    public final ClientFiles clientFiles = new ClientFiles();
    private final Set<String> saved = new HashSet<>();

    // -- Private fields --

    private final Map<String, Function<String, RemoteView>> viewFactoryMap = new LinkedHashMap<>();
    private final Map<String, RemoteView> viewInstanceMap = new LinkedHashMap<>();
    private Map<String, Object> formMap = new LinkedHashMap<>();
    private String baseWebSocketUrl = "";
    /**
     * Whether the next address the host gives is the page's first: it takes the place of the browser's entry (the
     * address the page was opened at) instead of adding one.
     */
    private boolean firstAddressDue = true;
    /**
     * Whether the browser's address changed while the page was not connected (a Back or Forward): the host was told
     * nothing, and the next address it gives takes the place of the entry the browser is at, so the two agree again.
     */
    boolean addressMovedWhileDown;

    ScopeCoordinator(Browser browser, String syncNamespace, ClientStorage sessionStorage,
            ClientStorage persistentStorage) {
        this.browser = browser;
        this.locale = () -> new ClientLocale(browser.language(), browser.timeZone());
        this.dataSecurity = new DataSecurity(browser);
        this.intentKey = ClientStorage.BRIDGE_LOCAL_PREFIX + syncNamespace + "intent";
        viewMap.put(BROWSER_VSID, new ViewBinding(BROWSER_VSID));

        // The tab's session id survives F5; a tab with none asks the host for its own when it starts
        String stored = browser.sessionItem(SESSION_ID_KEY);
        this.id = stored != null ? stored : "";

        this.sessionStorage = sessionStorage;
        this.persistentStorage = persistentStorage;

        String wsProtocol = "https:".equals(browser.locationProtocol()) ? "wss://" : "ws://";
        this.baseWebSocketUrl = wsProtocol + browser.locationHost();

        this.contextExchanger = new FlushRequestContext(this);
        this.reconnectController = new ReconnectController(this);
        this.viewGarbageCollector = new ViewGarbageCollector(this);
    }

    // -- Public API --

    public String getBaseWebSocketUrl() {
        return baseWebSocketUrl;
    }

    public void registerView(String viewId, Function<String, RemoteView> factory) {
        viewFactoryMap.put(viewId, factory);
    }

    public void start() {
        if (id.isEmpty()) {
            newSessionId(1000, this::start);
            return;
        }
        browser.log("App ID: " + id);

        browser.onPopState(this::onPopState);

        String hash = browser.locationHash();
        if (hash.length() > 1) {
            // Browser: hash survives F5 — use it directly.
            path = hash.substring(1);
        } else {
            // Tauri native shell: WebView always starts fresh without a hash.
            // Restore the last visited path from persistent storage so the user
            // returns to the same screen after closing and reopening the app.
            String saved = browser.localItem(intentKey);
            path = (saved != null && !saved.isEmpty()) ? saved : "/";
        }
        firstAddressDue = true;

        // the start waits in the queue for the handshake's answer; its address goes straight into the form, so a shell
        // that starts while the page is down still starts at it
        formDataOf(BROWSER_VSID).put("p.path", path);
        submit(BROWSER_VSID, -1);
        assureContextExchangerIsConnected();
    }

    public void assureContextExchangerIsConnected() {
        if (id.isEmpty()) {
            return; // the session id is still on its way: the start connects once it comes
        }
        contextExchanger.open(reconnectController.url());
    }

    // -- Storage --

    /**
     * What the page keeps, for the first message after a handshake: each scope's entries, ciphered with the connection
     * key; a scope with nothing kept is left out, and {@code onDone} gets {@code null} when nothing is kept at all.
     */
    void storageForTheHost(Consumer<Map<String, Object>> onDone) {
        var sessionEntries    = sessionStorage.all();
        var persistentEntries = persistentStorage.all();
        var secureEntries     = persistentStorage.secure().all();

        int total = sessionEntries.size() + persistentEntries.size() + secureEntries.size();
        if (total == 0) {
            onDone.accept(null);
            return;
        }

        var sessionMap    = new LinkedHashMap<String, String>();
        var persistentMap = new LinkedHashMap<String, String>();
        var secureMap     = new LinkedHashMap<String, String>();
        int[] remaining   = {total};

        Runnable checkDone = () -> {
            remaining[0]--;
            if (remaining[0] == 0) {
                var out = new LinkedHashMap<String, Object>();
                if (!sessionMap.isEmpty())    out.put("session",           sessionMap);
                if (!persistentMap.isEmpty()) out.put("persistent",        persistentMap);
                if (!secureMap.isEmpty())     out.put("persistent-secure", secureMap);
                onDone.accept(out.isEmpty() ? null : out);
            }
        };

        cipherEntries(sessionEntries,    sessionMap,    checkDone);
        cipherEntries(persistentEntries, persistentMap, checkDone);
        cipherEntries(secureEntries,     secureMap,     checkDone);
    }

    private void cipherEntries(Map<String, String> entries, Map<String, String> out, Runnable checkDone) {
        for (var entry : entries.entrySet()) {
            var key   = entry.getKey();
            var value = entry.getValue();
            dataSecurity.cipher(value, ciphered -> {
                if (!ciphered.isEmpty()) {
                    out.put(key, ciphered);
                }
                checkDone.run();
            });
        }
    }

    /**
     * Applies a storage delta received from the server.
     * Null/empty values mean removal; non-empty values are deciphered and stored.
     */
    @SuppressWarnings("unchecked")
    public void applyStorageDelta(Map<String, Object> delta) {
        applyScope((Map<String, Object>) delta.get("session"),           sessionStorage,              false);
        applyScope((Map<String, Object>) delta.get("persistent"),        persistentStorage,           false);
        applyScope((Map<String, Object>) delta.get("persistent-secure"), persistentStorage.secure(),  true);
    }

    private void applyScope(Map<String, Object> scope, ClientStorage storage, boolean secure) {
        if (scope == null) return;
        for (var entry : scope.entrySet()) {
            var key     = entry.getKey();
            if (!secure && key.startsWith(ClientStorage.SECURE_KEY_PREFIX)) {
                // the secure scope's values are kept under that prefix, next to the plain ones: refused in a plain one
                browser.warn("[storage] a plain scope's key may not start with " + ClientStorage.SECURE_KEY_PREFIX + ": " + key);
                continue;
            }
            var ciphered = entry.getValue();
            if (!(ciphered instanceof String s) || s.isEmpty()) {
                storage.remove(key);
            } else {
                dataSecurity.decipher(s, plaintext -> {
                    if (!plaintext.isEmpty()) {
                        storage.set(key, plaintext);
                    } else {
                        browser.warn("[storage] a value that does not decipher is refused: " + key);
                    }
                });
            }
        }
    }

    /**
     * Shows {@code uri} as the page's address. The first one of the page and ({@code replace}) the answer to a Back or
     * Forward take the place of the browser's entry: the first would otherwise leave behind the address the page was
     * opened at, which Back would revisit, and the answer to a Back is the entry the browser is on. Any other address
     * is a new entry; the address the page is at already, none. An address the host marks to replace the entry
     * ({@code asked}: the places whose entries go too, {@code uriReplaceUnder}, none for the current entry alone;
     * {@code null} unmarked) takes the place of the current entry and of the entries just before it of those places:
     * it lands on the earliest of them, or goes back to the entry before them when it is that address, so the same
     * destination is never two entries in a row; the {@code popstate} that brings finds the page at its path, or writes
     * the address in the entry it came to ({@link #steppingBackTo}), and sends nothing. While that step is on its way,
     * the newest address waits for it and takes the place of the entry it lands on: the page does not write in the entry
     * it is leaving, and a second replace goes no further back than the first. Whether the address changed: while the
     * step is on its way, whether it differs from the one the entry it lands on gets.
     */
    /**
     * While a step back the bridge took is on its way (its {@code popstate} has not come yet), the address the entry it
     * lands on gets at that {@code popstate}: the one the step was for, or the newest the host gave meanwhile.
     * {@code null} when no step is on its way.
     */
    private String steppingBackTo;

    boolean showAddress(String uri, boolean replace, Set<String> asked) {
        path = uri;
        boolean first = firstAddressDue;
        firstAddressDue = false;
        persistUri(uri);
        var hash = "#" + uri;
        if (steppingBackTo != null) {
            boolean changed = !hash.equals(steppingBackTo);
            steppingBackTo = hash;
            return changed;
        }
        if (hash.equals(browser.locationHash())) {
            return false;
        }
        if (asked != null) {
            var trail = browser.historyTrail();
            var under = 0;
            while (under < trail.size() && asked.contains(placeOf(trail.get(trail.size() - 1 - under)))) {
                under++;
            }
            if (under < trail.size() && hash.equals(trail.get(trail.size() - 1 - under))) {
                steppingBackTo = hash;
                browser.go(-(under + 1));
            } else if (under > 0) {
                steppingBackTo = hash;
                browser.go(-under);
            } else {
                browser.replaceHash(hash);
            }
        } else if (replace || first) {
            browser.replaceHash(hash);
        } else {
            browser.pushHash(hash);
        }
        return true;
    }

    /**
     * Keeps the current address, in the bridge's own key of {@code localStorage} (not the application's, which the
     * host keeps a copy of), so that a native shell (Tauri desktop/mobile) restores it on its next launch.
     * <p>
     * Login paths are intentionally excluded — the server will redirect there
     * automatically if the session is not valid.
     */
    private void persistUri(String u) {
        if (u == null || u.isEmpty() || u.startsWith("/login")) return;
        browser.setLocalItem(intentKey, u);
    }

    // -- A page that stops --

    /**
     * Whether this page stopped: the host refused this client's protocol version (the page is out of date), the page
     * can't secure the session, or another connection took the session over. Nothing more is sent; the browser's alert
     * says why, and its OK reloads the page.
     */
    public boolean isOutdated() {
        return contextExchanger.isStopped();
    }

    /**
     * Tells the user the page stopped: the browser's alert, {@code {"id": -1, "args": [message]}}, on the Browser
     * View, whose view is created if the host never sent its scope (a refusal comes before any scope).
     */
    void showStopped(String message) {
        var scope = viewMap.get(BROWSER_VSID);
        var values = scope.getValues();
        values.remove(ReconnectController.ERROR_FIELD);
        var alert = new LinkedHashMap<String, Object>();
        alert.put("id", CLIENT_ALERT);
        alert.put("args", List.of(message));
        values.put("alertMessage", alert);
        ensureViewInstance(BROWSER_VSID);
        scope.forceUpdate();
    }

    /**
     * The host does not know this session (close code 4001: its key changed, or the session was made elsewhere): the id
     * kept in the tab is forgotten, so that the new page asks the host for another. If that one is refused too, before
     * the host answered a handshake, the page stops and tells the user, instead of reloading forever.
     */
    void sessionInvalid() {
        browser.removeSessionItem(SESSION_ID_KEY);
        if (browser.sessionItem(RELOADED_FOR_4001) != null) {
            browser.removeSessionItem(RELOADED_FOR_4001);
            contextExchanger.stop(outdatedMessage);
            return;
        }
        browser.setSessionItem(RELOADED_FOR_4001, "1");
        browser.reload();
    }

    /** The host accepted this page's session: a later refusal may reload it again. */
    void sessionAccepted() {
        browser.removeSessionItem(RELOADED_FOR_4001);
    }

    // -- Scope application --

    /**
     * Applies the scopes the host sent: a patch ({@code "~": true}) is merged into what the view has, any other
     * replaces it. A view is created when its scope first arrives — which may be in a later
     * message than the one where its parent started pointing at it ({@code "contentViewId"}): the parent, drawn then
     * without it, is drawn again once the view exists.
     */
    @SuppressWarnings("unchecked")
    public void applyScopes(List<?> scopeList) {
        List<String> created = null;
        for (int i = 0, len = scopeList.size(); i < len; i++) {
            var item = scopeList.get(i);
            if (item instanceof Map<?, ?> scopeMap) {
                var map = (Map<String, Object>) scopeMap;
                var vsidObj = map.get("#");
                if (vsidObj instanceof String vsid) {
                    ViewBinding viewScope = viewMap.computeIfAbsent(vsid, ViewBinding::new);
                    viewGarbageCollector.sent(vsid);

                    if (ensureViewInstance(vsid)) {
                        if (created == null) {
                            created = new ArrayList<>();
                        }
                        created.add(vsid);
                    }

                    if (Boolean.TRUE.equals(map.get(ViewBinding.PATCH))) {
                        viewScope.mergeValues(map);
                    } else {
                        viewScope.setValues(map);
                    }
                }
            }
        }
        if (created != null) {
            redrawReferrers(created);
        }
    }

    /** Draws again each view whose scope points at one of the views just created ({@code "<field>ViewId(s)"}). */
    private void redrawReferrers(List<String> created) {
        for (var scope : viewMap.values()) {
            if (created.contains(scope.getVsid())) {
                continue; // drawn with its own values
            }
            for (var entry : scope.getValues().entrySet()) {
                var key = entry.getKey();
                var value = entry.getValue();
                boolean refers = key.endsWith("ViewId") && value instanceof String id && created.contains(id)
                        || key.endsWith("ViewIds") && value instanceof List<?> ids && ids.stream().anyMatch(created::contains);
                if (refers) {
                    scope.forceUpdate();
                    break;
                }
            }
        }
    }

    /** @return whether the view was created now */
    private boolean ensureViewInstance(String vsid) {
        if (viewInstanceMap.containsKey(vsid))
            return false;

        int colonIdx = vsid.indexOf(':');
        String viewId = colonIdx > 0 ? vsid.substring(0, colonIdx) : vsid;

        var factory = viewFactoryMap.get(viewId);
        if (factory == null) {
            browser.warn("No view factory for viewId: " + viewId);
            return false;
        }

        var view = factory.apply(vsid);
        viewInstanceMap.put(vsid, view);

        var scope = viewMap.get(vsid);
        if (scope != null) {
            scope.setForceUpdate(view::forceUpdate);
        }

        viewGarbageCollector.mount(vsid);
        return true;
    }

    // -- Files --

    /**
     * Keeps the files the user chose — each a browser's {@code File} or a {@link ClientFile} — until the host reads
     * them, and tells what an event sends of each (its id, name, size and type): a generated emitter's
     * {@code EventSink.chooseFiles} calls it.
     */
    public List<Map<String, Object>> chooseFiles(List<?> files) {
        if (!isConnected) {
            // like every input while the page says it is not connected: none is kept, and none was chosen
            return List.of();
        }
        var chosen = new ArrayList<ClientFile>();
        for (var file : files) {
            chosen.add(file instanceof ClientFile given ? given : browser.clientFile((JSObject) file));
        }
        return clientFiles.choose(chosen);
    }

    /** The address of a download a scope carries ({@code {"name", "type", "url"}}), or {@code null} for none. */
    public String downloadUrl(Map<String, Object> download) {
        if (download == null || !(download.get("url") instanceof String url) || id == null) {
            return null;
        }
        var base = reconnectController.url()
                .replaceFirst("^ws", "http");
        return url.startsWith("http:") || url.startsWith("https:") ? url : base + "/" + url;
    }

    /**
     * Saves a download, or opens it when it is {@code inline}, once: a view that draws the same download again saves
     * nothing more (the host takes it out of its field once it is fetched).
     */
    public void saveDownload(Map<String, Object> download) {
        var url = downloadUrl(download);
        if (url == null || !saved.add(url)) {
            return;
        }
        browser.openDownload(url, String.valueOf(download.get("name")), Boolean.TRUE.equals(download.get("inline")));
    }

    // -- Form fields and event submission --

    /** A value that goes out ciphered with the key of the connection it goes on (a password). */
    public void setSecretFormField(String vsid, String fieldName, String fieldValue) {
        setFormField(vsid, fieldName, new SecretValue(fieldValue));
    }

    /** Sets a form field for the next event; while the page is not connected, none is kept (see {@link #submit}). */
    @SuppressWarnings("unchecked")
    public void setFormField(String vsid, String fieldName, Object fieldValue) {
        if (contextExchanger.down) {
            return;
        }
        formDataOf(vsid).put(fieldName, fieldValue);
    }

    /** The form data of a view for the next event, made the first time. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> formDataOf(String vsid) {
        return (Map<String, Object>) formMap.computeIfAbsent(vsid, k -> new LinkedHashMap<>());
    }

    /**
     * Holds what the user typed in a field of a form as the view's scope's value of it ({@code null} none), with no
     * redraw: a value the host writes back that differs from it is then a change. While the page is not connected none
     * is kept, as no form field is.
     */
    public void setScopeField(String vsid, String name, Object value) {
        var view = viewMap.get(vsid);
        if (contextExchanger.down || view == null) {
            return;
        }
        if (value == null) {
            view.getValues().remove(name);
        } else {
            view.getValues().put(name, value);
        }
    }

    /**
     * Sends a view's event, with the form fields set since the last one. Refused while the page is not connected (from
     * a drop until a handshake is answered): no request is made, nothing waits for the connection, and the fields set
     * for it are dropped, so nothing the user did meanwhile runs later; the page shows the connection's state from the
     * browser's scope ({@code error}). The page's own requests (its start, the keep-alive) are not refused.
     *
     * @return whether it went
     */
    public boolean submit(String vsid, int eventId) {
        if (isOutdated()) {
            // the alert's OK: a new page brings a client the host speaks to
            if (BROWSER_VSID.equals(vsid) && eventId == ON_ALERT_OK) {
                browser.reload();
            }
            return false;
        }
        return send(vsid, eventId, BROWSER_VSID.equals(vsid));
    }

    /** As {@link #submit}, without the page's activity indicator; whether it went. */
    public boolean submitSilent(String vsid, int eventId) {
        if (isOutdated()) {
            return false;
        }
        return send(vsid, eventId, true);
    }

    private boolean send(String vsid, int eventId, boolean silent) {
        boolean own = BROWSER_VSID.equals(vsid) && (eventId == -1 || eventId == FlushRequestContext.KEEP_ALIVE_EVENT);
        Map<String, Object> oldFormMap = this.formMap;
        this.formMap = new LinkedHashMap<>();
        if (contextExchanger.down && !own) {
            clientFiles.forgetIn(oldFormMap);
            return false;
        }
        contextExchanger.submit(oldFormMap, vsid, eventId, silent);
        return true;
    }

    /**
     * The page went down: the form fields its views set for an event that has not gone are dropped, with the files they
     * name, so nothing the user did before the drop goes with an event after it; none is kept until a handshake is
     * answered (see {@link #setFormField}).
     */
    void dropForm() {
        clientFiles.forgetIn(formMap);
        formMap = new LinkedHashMap<>();
    }

    // -- View tree access --

    public RemoteView getViewInstance(String vsid) {
        return vsid != null ? viewInstanceMap.get(vsid) : null;
    }

    public ViewBinding getViewScope(String vsid) {
        return vsid != null ? viewMap.get(vsid) : null;
    }

    public HTMLElement getViewElement(String vsid) {
        var view = getViewInstance(vsid);
        return view != null ? view.getElement() : null;
    }

    public boolean isSubmitting() {
        var scope = viewMap.get(BROWSER_VSID);
        if (scope != null) {
            return scope.getBoolean("submitting");
        }
        return false;
    }

    // -- Browser navigation --

    /** The place an address names: its text before the {@code ?}, without the {@code #}. */
    private static String placeOf(String hash) {
        var end = hash.indexOf('?');
        var name = end < 0 ? hash : hash.substring(0, end);
        return name.startsWith("#") ? name.substring(1) : name;
    }

    private void onPopState() {
        if (steppingBackTo != null) {
            // the page's own step back over the entries an address took the place of: the newest address goes in the
            // entry it came to, and the host, which published it, is told nothing
            var landing = steppingBackTo;
            steppingBackTo = null;
            if (!landing.equals(browser.locationHash())) {
                browser.replaceHash(landing);
            }
            return;
        }
        String hash = browser.locationHash();
        if (hash.startsWith("#") && hash.length() > 1) {
            String newPath = hash.substring(1);
            if (!newPath.equals(path)) {
                if (contextExchanger.down) {
                    // not connected: the Back goes nowhere, and the host's address, once it answers, takes the entry back
                    addressMovedWhileDown = true;
                    return;
                }
                path = newPath;
                setFormField(BROWSER_VSID, "p.path", newPath);
                submit(BROWSER_VSID, -2);
                contextExchanger.historyRequested();
            }
        }
    }

    /**
     * Asks the host for a session id ({@code /api/session/init}), each answer another: two pages that load at the same
     * instant never share one. A host that does not answer (unreachable, full, or silent for 10 s) is asked again,
     * waiting longer each time, up to 30 s; each failed try is told in the console.
     */
    private void newSessionId(int wait, Runnable then) {
        browser.requestSessionId(appId -> {
            if (!appId.isEmpty()) {
                this.id = appId;
                browser.setSessionItem(SESSION_ID_KEY, appId);
                then.run();
            } else {
                browser.setTimeout(() -> newSessionId(Math.min(wait * 2, 30_000), then), wait);
            }
        });
    }
}
