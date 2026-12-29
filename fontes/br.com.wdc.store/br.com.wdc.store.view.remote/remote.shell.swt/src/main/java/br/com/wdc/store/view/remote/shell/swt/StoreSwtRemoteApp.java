package br.com.wdc.store.view.remote.shell.swt;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.MessageBox;
import org.eclipse.swt.widgets.Shell;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.storage.PreferencesClientStorage;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.remote.bridge.java.HostClient;
import br.com.wdc.framework.cube.remote.bridge.java.model.HostResponse;
import br.com.wdc.framework.cube.remote.bridge.java.model.ScopeSnapshot;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.swt.AbstractViewSwt;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.util.I18n;
import br.com.wdc.store.view.swt.util.ProductImageCache;

/**
 * SWT shell application that renders WDC Store using the scopes it receives from the Host server.
 * <p>
 * The app:
 * <ol>
 * <li>Connects to the Host via {@link HostClient}</li>
 * <li>Creates SWT views from {@code swt.commons} keyed by classId</li>
 * <li>Supplies each view with a {@code scopeSupplier} that translates {@code ScopeSnapshot} values into typed Scope objects</li>
 * <li>Sends events back to the Host via non-blocking {@code submit()}</li>
 * <li>A background listener thread applies host responses on the UI thread</li>
 * <li>A render timer flushes dirty views at ~60 fps</li>
 * </ol>
 */
public class StoreSwtRemoteApp implements SwtApp, RemoteViewContext {

	private static final int FRAME_INTERVAL_MS = 16;
	private static final Logger LOG = LoggerFactory.getLogger(StoreSwtRemoteApp.class);

	private final Display display;
	private final Shell shell;
	private Composite offscreen;

	private HostClient hostClient;
	private final ClientStorage persistentStorage = new PreferencesClientStorage(StoreSwtRemoteApp.class);

	/** vsid → view */
	private final Map<String, AbstractViewSwt> viewRegistry = new ConcurrentHashMap<>();

	/** Views that need a doUpdate() call on the next render tick */
	private final Set<AbstractViewSwt> dirtyViews = Collections.newSetFromMap(new ConcurrentHashMap<>());

	/** The view each scope rebuilt from the host's scopes is drawn by (the one the host referred to). */
	private final Map<Scope, AbstractViewSwt> drawnBy = Collections.synchronizedMap(new WeakHashMap<>());

	/** classId → factory(vsid) */
	private final Map<String, Function<String, AbstractViewSwt>> viewFactories = new ConcurrentHashMap<>();

	/** Whether the host's alert is on screen: a scope that brings it again meanwhile does not show it twice. */
	private boolean alertShown;

	/** Whether the alert of a page that stopped ({@link HostClient#isOutdated()}) was shown. */
	private boolean outdatedShown;

	private final AtomicReference<Runnable> renderTimerRunnable = new AtomicReference<>(() -> {
	});

	public StoreSwtRemoteApp(Display display, Shell shell) {
		this.display = display;
		this.shell = shell;
		this.offscreen = new Composite(shell, SWT.NONE);
		this.offscreen.setVisible(false);
		this.offscreen.setSize(0, 0);
		this.registerViewFactories();
	}

	// :: SwtApp

	@Override
	public Display getDisplay() {
		return this.display;
	}

	@Override
	public Shell getShell() {
		return this.shell;
	}

	@Override
	public Composite getOffscreen() {
		return this.offscreen;
	}

	@Override
	public void setRootPane(Composite pane) {
		// No-op: RootViewSwt sets topControl on the shell's StackLayout directly
	}

	@Override
	public void markDirty(AbstractViewSwt view) {
		this.dirtyViews.add(view);
	}

	@Override
	public void submitAction(Runnable action) {
		// Events are non-blocking WS submits — run directly on the UI thread
		action.run();
	}

	@Override
	public void onActionError(String context, Throwable e) {
		LOG.error("Action error in {}: {}", context, e.getMessage(), e);
	}

	// :: Connect

	private static final String STORAGE_KEY_INTENT = "session.intent";

	/**
	 * Starts the page — at the last address, if it was not the login — and the listener thread and render loop, and waits
	 * for the host's first screen. Call from the UI thread before the event loop.
	 *
	 * @throws TimeoutException if the host does not answer the page's start in time; the client keeps connecting
	 */
	public void connect(String serverUrl) throws Exception {
		LOG.info("Connecting to {}", serverUrl);
		// The product images come from the backend's image route, as a browser's do
		var base = serverUrl.endsWith("/") ? serverUrl.substring(0, serverUrl.length() - 1) : serverUrl;
		ProductImageCache.getInstance()
				.useImages(new ProductImageRoute(URI.create(base)));

		var savedIntent = persistentStorage.get(STORAGE_KEY_INTENT);
		var path = savedIntent != null && !savedIntent.startsWith("login") ? savedIntent : null;
		this.hostClient = HostClient.open(new HostClient.Options(serverUrl).withPath(path)
				.withPersistentStorage(persistentStorage));

		var started = new CountDownLatch(1);
		this.startListenerThread(started);
		this.startRenderLoop();
		if (!started.await(10, TimeUnit.SECONDS)) {
			throw new TimeoutException("The host did not answer the page's start (" + serverUrl + ")");
		}
	}

	private void persistUri(String uri) {
		if (uri == null) return;
		var path = uri.contains("#") ? uri.substring(uri.indexOf('#') + 1) : uri;
		if (!path.isBlank()) {
			persistentStorage.set(STORAGE_KEY_INTENT, path);
		}
	}

	// :: Internal

	private void registerViewFactories() {
		this.viewFactories.put(RootViewSwtRemote.CID, vsid -> new RootViewSwtRemote(this, vsid, this));
		this.viewFactories.put(LoginViewSwtRemote.CID, vsid -> new LoginViewSwtRemote(this, vsid, this));
		this.viewFactories.put(HomeViewSwtRemote.CID, vsid -> new HomeViewSwtRemote(this, vsid, this));
		this.viewFactories.put(CartViewSwtRemote.CID, vsid -> new CartViewSwtRemote(this, vsid, this));
		this.viewFactories.put(CartItemViewSwtRemote.CID, vsid -> new CartItemViewSwtRemote(this, vsid, this));
		this.viewFactories.put(ProductViewSwtRemote.CID, vsid -> new ProductViewSwtRemote(this, vsid, this));
		this.viewFactories.put(ProductsPanelViewSwtRemote.CID, vsid -> new ProductsPanelViewSwtRemote(this, vsid, this));
		this.viewFactories.put(PurchasesPanelViewSwtRemote.CID, vsid -> new PurchasesPanelViewSwtRemote(this, vsid, this));
		this.viewFactories.put(ReceiptViewSwtRemote.CID, vsid -> new ReceiptViewSwtRemote(this, vsid, this));
		this.viewFactories.put(ConfirmViewSwtRemote.CID, vsid -> new ConfirmViewSwtRemote(this, vsid, this));
		this.viewFactories.put(AlertViewSwtRemote.CID, vsid -> new AlertViewSwtRemote(this, vsid, this));
	}

	private void applyResponse(HostResponse resp) {
		// Create views for newly published vsids
		for (var snapshot : resp.scopes()) {
			var vsid = snapshot.instanceId();
			if (!this.viewRegistry.containsKey(vsid)) {
				var classId = classIdOf(vsid);
				var factory = this.viewFactories.get(classId);
				if (factory != null) {
					var view = factory.apply(vsid);
					this.viewRegistry.put(vsid, view);
				} else {
					LOG.debug("No factory for classId={} (vsid={})", classId, vsid);
				}
			}
			var view = this.viewRegistry.get(vsid);
			if (view != null) {
				this.markDirty(view);
			}
		}

		var browser = this.scope(HostClient.BROWSER_VSID);
		if (resp.scopes()
				.stream()
				.anyMatch(snapshot -> HostClient.BROWSER_VSID.equals(snapshot.instanceId()))) {
			this.showHostAlert(browser);
		}

		// The views the host let go of
		for (var vsid : resp.releasedViews()) {
			var view = this.viewRegistry.remove(vsid);
			if (view != null) {
				view.release();
			}
		}
	}

	/** The host's alert of an unexpected error; its argument, when present, is the cause's message. */
	private static final int ALERT_UNEXPECTED_ERROR = -1;

	/**
	 * The host's alert (the browser's {@code alertMessage}: {@code {id, args}}), drawn whenever the browser's scope brings
	 * it: the same alert shown again comes as the same value again. It stays until dismissed, which tells the host
	 * (event 1 of the browser), whose alert action may run then.
	 */
	private void showHostAlert(ScopeSnapshot browser) {
		var alert = browser != null ? browser.getMap("alertMessage") : Map.<String, Object>of();
		if (alert.isEmpty() || this.alertShown) {
			return;
		}
		var alertId = alert.get("id") instanceof Number id ? id.intValue() : 0;
		var args = new ArrayList<String>();
		if (alert.get("args") instanceof List<?> list) {
			for (var item : list) {
				args.add(String.valueOf(item));
			}
		}
		var first = args.isEmpty() || args.get(0)
				.isEmpty() ? null : args.get(0);
		String message;
		if (alertId == ALERT_UNEXPECTED_ERROR) {
			message = first != null
					? I18n.format(StoreMessages.ERROR_UNEXPECTED_WITH_CAUSE, Map.of("cause", first))
					: I18n.text(StoreMessages.ERROR_UNEXPECTED);
		} else {
			// an application's own alert brings its text as its first argument
			message = first != null ? first : I18n.text(StoreMessages.ERROR_UNEXPECTED);
		}
		this.openAlert(message);
	}

	/**
	 * The client's own alert of a page that stopped (the host refused its version, or another connection took the
	 * session over): its text as the client has it; its OK starts the page again.
	 */
	private void showOutdatedAlert() {
		var browser = this.scope(HostClient.BROWSER_VSID);
		var args = browser != null && browser.getMap("alertMessage")
				.get("args") instanceof List<?> list ? list : List.of();
		this.openAlert(args.isEmpty() ? I18n.text(StoreMessages.ERROR_UNEXPECTED) : String.valueOf(args.get(0)));
	}

	private void openAlert(String message) {
		this.alertShown = true;
		this.display.asyncExec(() -> {
			if (this.shell.isDisposed()) {
				return;
			}
			var box = new MessageBox(this.shell, SWT.ICON_WARNING | SWT.OK);
			box.setText(I18n.text(StoreMessages.ALERT_TITLE));
			box.setMessage(message);
			box.open();
			this.alertShown = false;
			this.submitEvent(HostClient.BROWSER_VSID, 1, Map.of());
		});
	}

	/** Reads the host's messages; {@code started} counts down once the page's start is answered. */
	private void startListenerThread(CountDownLatch started) {
		var client = this.hostClient;
		var thread = new Thread(() -> {
			var shouldStop = false;
			while (!shouldStop && !this.display.isDisposed() && this.hostClient == client) {
				try {
					if (client.isOutdated()) {
						if (!this.outdatedShown) {
							this.outdatedShown = true;
							this.display.asyncExec(this::showOutdatedAlert);
						}
					} else {
						this.outdatedShown = false;
					}
					var resp = client.awaitResponse(Duration.ofSeconds(1));
					persistUri(resp.uri());
					if (resp.requestId() != null && resp.requestId() >= client.startRequestId()) {
						started.countDown();
					}
					this.display.asyncExec(() -> this.applyResponse(resp));
				} catch (TimeoutException e) {
					// no message for a while: look again
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					shouldStop = true;
				} catch (Exception e) {
					LOG.error("Listener error: {}", e.getMessage(), e);
					shouldStop = true;
				}
			}
		}, "swt-remote-listener");
		thread.setDaemon(true);
		thread.start();
	}

	private void startRenderLoop() {
		this.renderTimerRunnable.set(() -> {
			if (!this.display.isDisposed()) {
				this.flushDirtyViews();
				this.display.timerExec(FRAME_INTERVAL_MS, this.renderTimerRunnable.get());
			}
		});
		this.display.timerExec(FRAME_INTERVAL_MS, this.renderTimerRunnable.get());
	}

	private void flushDirtyViews() {
		var batch = new ArrayList<>(this.dirtyViews);
		this.dirtyViews.removeAll(batch);
		for (var view : batch) {
			if (!view.getElement().isDisposed()) {
				view.performUpdate();
			}
		}
	}

	private void submitEvent(String vsid, int eventCode, Map<String, Object> form) {
		if (this.hostClient != null) {
			this.hostClient.submit(vsid, eventCode, form);
		}
	}

	@Override
	public ViewContract.EventSink sink(String vsid) {
		return new ViewContract.EventSink() {

			@Override
			public void send(int code, Map<String, Object> form) {
				submitEvent(vsid, code, form);
			}

			/** The shell shows no busy state: it goes as any other. */
			@Override
			public void sendSilent(int code, Map<String, Object> form) {
				send(code, form);
			}

			/** In this view's scope, with no redraw: the widget shows it already. */
			@Override
			public void state(String field, Object value) {
				hostClient.setScopeField(vsid, field, value);
			}

			/** Kept by the client, in this view's form, for the next event. */
			@Override
			public void keep(Map<String, Object> form) {
				form.forEach((name, value) -> hostClient.setFormField(vsid, name, value));
			}

			/** The text, ciphered with the key of the socket its request goes on. */
			@Override
			public Object secret(String clearText) {
				return HostClient.secret(clearText);
			}

			/** Each a path, a file or bytes with a name, kept by the client until the host reads it. */
			@Override
			public List<Map<String, Object>> chooseFiles(List<?> files) {
				return hostClient.chooseFiles(files);
			}
		};
	}

	@Override
	public ScopeSnapshot scope(String vsid) {
		return this.hostClient != null ? this.hostClient.scope(vsid) : null;
	}

	@Override
	public String downloadUrl(Map<String, Object> download) {
		var client = this.hostClient;
		return client != null && download != null ? client.downloadUrl(download) : null;
	}

	@Override
	public AbstractViewSwt viewLookup(String vsid) {
		return this.viewRegistry.get(vsid);
	}

	@Override
	public <S extends Scope> S drawnBy(S scope, String vsid) {
		var view = this.viewLookup(vsid);
		if (view != null) {
			this.drawnBy.put(scope, view);
		}
		return scope;
	}

	@Override
	public AbstractViewSwt viewOf(Scope scope) {
		return scope != null ? this.drawnBy.get(scope) : null;
	}

	/** The host says which views are gone ({@code releasedViews}): a view no other view holds just waits for it. */
	@Override
	public void viewLeft(AbstractViewSwt view) {
		// NOOP
	}

	@Override
	public void forgetView(AbstractViewSwt view) {
		this.viewRegistry.values().remove(view);
		this.dirtyViews.remove(view);
	}

	// :: Utilities

	private static String classIdOf(String vsid) {
		int colon = vsid.lastIndexOf(':');
		return colon >= 0 ? vsid.substring(0, colon) : vsid;
	}

	public void stop() {
		this.renderTimerRunnable.set(() -> {
		});
		if (this.hostClient != null) {
			try {
				this.hostClient.close();
			} catch (Exception e) {
				LOG.debug("Ignored error closing HostClient: {}", e.getMessage());
			}
			this.hostClient = null;
		}
		ProductImageCache.getInstance().dispose();
		ProductImageCache.getInstance().useImages(null);
	}
}
