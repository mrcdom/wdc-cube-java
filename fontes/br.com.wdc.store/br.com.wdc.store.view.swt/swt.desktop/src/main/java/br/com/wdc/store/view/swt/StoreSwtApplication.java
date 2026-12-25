package br.com.wdc.store.view.swt;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.storage.InMemoryClientStorage;
import br.com.wdc.framework.commons.storage.PreferencesClientStorage;
import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.i18n.Message;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.RootKeys;
import br.com.wdc.store.presentation.presenter.RootScope;
import br.com.wdc.store.presentation.presenter.open.login.LoginScope;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptScope;
import br.com.wdc.store.view.swt.impl.AlertViewSwt;
import br.com.wdc.store.view.swt.impl.CartItemViewSwt;
import br.com.wdc.store.view.swt.impl.CartViewSwt;
import br.com.wdc.store.view.swt.impl.ConfirmViewSwt;
import br.com.wdc.store.view.swt.impl.HomeViewSwt;
import br.com.wdc.store.view.swt.impl.LoginViewSwt;
import br.com.wdc.store.view.swt.impl.ProductViewSwt;
import br.com.wdc.store.view.swt.impl.ProductsPanelViewSwt;
import br.com.wdc.store.view.swt.impl.PurchasesPanelViewSwt;
import br.com.wdc.store.view.swt.impl.ReceiptViewSwt;
import br.com.wdc.store.view.swt.impl.RootViewSwt;
import br.com.wdc.store.view.swt.util.ProductImageCache;

public class StoreSwtApplication extends StoreApplication implements SwtApp {

	private static final Log LOG = Log.getLogger(StoreSwtApplication.class);

	private static final int FRAME_INTERVAL_MS = 16; // ~60fps

	/** How long the shutdown waits for the action under way, then for the presenter lock. */
	private static final long SHUTDOWN_WAIT_MS = 2000;

	private final Display display;
	private final Shell shell;
	private final ReentrantLock presenterLock = new ReentrantLock();
	private final ExecutorService presenterExecutor = Executors.newSingleThreadExecutor(r -> {
		var t = new Thread(r, "presenter-worker");
		t.setDaemon(true);
		return t;
	});
	private Composite rootPane;
	private Composite offscreen;
	private final Map<String, AbstractViewSwt> dirtyViewMap = new ConcurrentHashMap<>();
	/** The view of each scope class: the presenters', the segments', the rows' and the dialogs'. */
	private final Map<Class<?>, Function<Scope, AbstractViewSwt>> factories = new HashMap<>();
	/** The view of each scope drawn, until it is released. */
	private final Map<Scope, AbstractViewSwt> views = new IdentityHashMap<>();
	/** The scope each view draws. */
	private final Map<AbstractViewSwt, Scope> scopes = new IdentityHashMap<>();
	/** The views whose last drawing failed (a view's identity is its equality). */
	private final Set<AbstractViewSwt> failingViews = ConcurrentHashMap.newKeySet();
	private Runnable renderTimerRunnable;
	private boolean devMode;
	private volatile boolean historyDirty;
	private String lastIntent;

	/** The presenters run the store's actions in this process ({@link StoreApiImpls#actions}). */
	public StoreSwtApplication(Display display, Shell shell) {
		super(StoreApiImpls::actions);
		// the desktop's language and time zone
		this.setClientLocale(new ClientLocale(Locale.getDefault().toLanguageTag(), ZoneId.systemDefault().getId()));
		this.display = display;
		this.shell = shell;
		this.renderTimerRunnable = ThrowingRunnable.noop();

		// Hidden container for views not yet connected to a visible slot
		this.offscreen = new Composite(shell, SWT.NONE);
		this.offscreen.setVisible(false);
		this.offscreen.setSize(0, 0);
		bindViews(this);
	}

	/**
	 * The view of each scope (the presenters', the segments', the rows', the dialogs'), with its scope supplier and event
	 * callbacks.
	 */
	@SuppressWarnings("unchecked")
	private static void bindViews(StoreSwtApplication app) {
		var rootView = app.onUiThread((RootScope s) -> {
			var v = new RootViewSwt(app); v.scopeSupplier = () -> s; return v; });
		var loginView = app.onUiThread((LoginScope s) -> {
			var v = new LoginViewSwt(app); v.scopeSupplier = () -> s;
			v.onEnter = s.onEnter::run; return v; });
		var homeView = app.onUiThread((HomeScope s) -> {
			var v = new HomeViewSwt(app); v.scopeSupplier = () -> s;
			v.onExit = s.onExit::run; v.onOpenCart = s.onOpenCart::run; return v; });
		var cartView = app.onUiThread((CartScope s) -> {
			var v = new CartViewSwt(app); v.scopeSupplier = () -> s;
			v.onOpenProducts = s.onOpenProducts::run; v.onBuy = s.onBuy::run;
			v.rowViews = () -> s.rows.get().stream()
					.map(app::viewOf)
					.filter(Objects::nonNull)
					.toList();
			return v; });
		var productView = app.onUiThread((ProductScope s) -> {
			var v = new ProductViewSwt(app); v.scopeSupplier = () -> s;
			v.onOpenProducts = s.onOpenProducts::run; v.onAddToCart = s.onAddToCart::run;
			v.onChangePrice = s.onChangePrice::run;
			v.onChangeImage = path -> s.onChangeImage.run(app.keepClientFile(path));
			return v; });
		var receiptView = app.onUiThread((ReceiptScope s) -> {
			var v = new ReceiptViewSwt(app); v.scopeSupplier = () -> s;
			v.onOpenProducts = s.onOpenProducts::run; v.onDownload = s.onDownload::run;
			v.takeDownload = () -> {
				var download = s.download.get();
				if (download != null) {
					s.download.setSilently(null); // saved once
					try {
						v.saveAs(download.name(), download.content());
					} catch (Exception e) {
						throw new IllegalStateException("the receipt could not be read", e);
					}
				}
			};
			return v; });
		var cartItemView = app.onUiThread((CartScope.CartItemScope row) -> {
			var v = new CartItemViewSwt(app); v.scopeSupplier = () -> row;
			v.onModifyQuantity = row.onModifyQuantity::run; v.onRemove = row.onRemove::run; return v; });
		var productsPanelView = app.onUiThread((HomeScope.ProductsPanelScope s) -> {
			var v = new ProductsPanelViewSwt(app); v.scopeSupplier = () -> s;
			v.onOpenProduct = s.onOpenProduct::run; return v; });
		var purchasesPanelView = app.onUiThread((HomeScope.PurchasesPanelScope s) -> {
			var v = new PurchasesPanelViewSwt(app); v.scopeSupplier = () -> s;
			v.onPageChange = s.onPageChange::run; v.onItemSizeCapacityChanged = s.onItemSizeCapacityChanged::run;
			v.onOpenReceipt = s.onOpenReceipt::run; return v; });
		var confirmView = app.onUiThread((ConfirmScope<Message> s) -> {
			var v = new ConfirmViewSwt(app); v.scopeSupplier = () -> s;
			v.onYes = s.onYes::run; v.onNo = s.onNo::run; return v; });
		var alertView = app.onUiThread((AlertScope<Message> s) -> {
			var v = new AlertViewSwt(app); v.scopeSupplier = () -> s;
			v.onClose = s.onClose::run; return v; });
		app.factories.put(RootScope.class, s -> rootView.apply((RootScope) s));
		app.factories.put(LoginScope.class, s -> loginView.apply((LoginScope) s));
		app.factories.put(HomeScope.class, s -> homeView.apply((HomeScope) s));
		app.factories.put(CartScope.class, s -> cartView.apply((CartScope) s));
		app.factories.put(ProductScope.class, s -> productView.apply((ProductScope) s));
		app.factories.put(ReceiptScope.class, s -> receiptView.apply((ReceiptScope) s));
		app.factories.put(CartScope.CartItemScope.class, s -> cartItemView.apply((CartScope.CartItemScope) s));
		app.factories.put(HomeScope.ProductsPanelScope.class, s -> productsPanelView.apply((HomeScope.ProductsPanelScope) s));
		app.factories.put(HomeScope.PurchasesPanelScope.class, s -> purchasesPanelView.apply((HomeScope.PurchasesPanelScope) s));
		app.factories.put(ConfirmScope.class, s -> confirmView.apply((ConfirmScope<Message>) s));
		app.factories.put(AlertScope.class, s -> alertView.apply((AlertScope<Message>) s));
	}

	/**
	 * Wraps a view factory so that it always executes on the SWT UI thread.
	 */
	private <P> Function<P, AbstractViewSwt> onUiThread(Function<P, AbstractViewSwt> factory) {
		return presenter -> {
			AbstractViewSwt swtView;
			if (this.display.getThread() == Thread.currentThread()) {
				swtView = factory.apply(presenter);
			} else {
				var result = new AbstractViewSwt[1];
				this.display.syncExec(() -> result[0] = factory.apply(presenter));
				swtView = result[0];
			}
			this.markDirty(swtView);
			return swtView;
		};
	}

	/** A load off the turn of the actions runs on a virtual thread. */
	@Override
	protected void startOffTurn(Runnable call) {
		Thread.ofVirtual().name("store-delivery").start(call);
	}

	/** A load's answer goes where the presenters run, as an action does. */
	@Override
	protected void dispatch(Runnable answer) {
		this.runPresenterAction(answer);
	}

	@Override
	public void submitAction(Runnable action) {
		runPresenterAction(action);
	}

	@Override
	public void onActionError(String context, Throwable e) {
		alertUnexpectedError(LOG, context, e);
	}

	public boolean isDevMode() {
		return this.devMode;
	}

	public void setDevMode(boolean devMode) {
		this.devMode = devMode;
	}

	public Display getDisplay() {
		return this.display;
	}

	public Shell getShell() {
		return this.shell;
	}

	/**
	 * Returns the hidden offscreen container. Views are created here and reparented to visible containers when needed.
	 */
	public Composite getOffscreen() {
		return this.offscreen;
	}

	public Composite getRootPane() {
		return this.rootPane;
	}

	public void setRootPane(Composite rootPane) {
		this.rootPane = rootPane;
	}

	/**
	 * Returns the reentrant lock used to synchronize view→presenter calls.
	 */
	public ReentrantLock getPresenterLock() {
		return this.presenterLock;
	}

	/**
	 * Submits a presenter action to execute on the dedicated worker thread, acquiring the presenter lock. The UI thread remains responsive.
	 */
	public void runPresenterAction(Runnable action) {
		this.presenterExecutor.execute(() -> {
			this.presenterLock.lock();
			try {
				action.run();
			} catch (RuntimeException caught) {
				this.onActionError("presenter action", caught);
			} finally {
				this.presenterLock.unlock();
			}
		});
	}
	
	/** Goes to the address; one that no longer opens (a receipt from a reset database) falls back to the root. */
	public void safeGo(String intent) {
		this.runPresenterAction(() -> {
			try {
				this.flip(intent);
			} catch (RuntimeException caught) {
				LOG.warn("Could not open " + intent + ": " + caught + "; going to the root");
				new RootKeys(this).flip();
			}
		});
	}

	public void start() {
		this.renderTimerRunnable = () -> {
			if (this.display.isDisposed()) {
				return;
			}
			try {
				this.flushHistory();
				this.flushDirtyViews();
			} catch (RuntimeException caught) {
				LOG.error("Render frame failed", caught);
			} finally {
				// The next frame is asked for even after a failure: without it nothing would be drawn again
				if (!this.display.isDisposed()) {
					this.display.timerExec(FRAME_INTERVAL_MS, this.renderTimerRunnable);
				}
			}
		};
		this.display.timerExec(FRAME_INTERVAL_MS, this.renderTimerRunnable);
	}

	/**
	 * On the UI thread, at shutdown: lets the action under way finish, then releases the views and the presenters under
	 * the presenter lock. An action stuck past the wait (one waiting on the UI thread, which is here) is left behind.
	 */
	@Override
	public void release() {
		this.renderTimerRunnable = ThrowingRunnable.noop();
		this.dirtyViewMap.clear();
		this.presenterExecutor.shutdown();
		var locked = false;
		try {
			if (!this.presenterExecutor.awaitTermination(SHUTDOWN_WAIT_MS, TimeUnit.MILLISECONDS)) {
				LOG.warn("The presenter thread did not finish its work in time");
				this.presenterExecutor.shutdownNow();
			}
			locked = this.presenterLock.tryLock(SHUTDOWN_WAIT_MS, TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (!locked) {
			LOG.warn("Releasing the presenters without the presenter lock: an action still holds it");
		}
		try {
			ProductImageCache.getInstance().dispose();
			var rootPresenter = this.getRootPresenter();
			if (rootPresenter != null) {
				// The root view, and with it every view it holds
				var rootView = this.viewIfAny(rootPresenter.scope);
				if (rootView != null) {
					rootView.release();
				}
			}
			// the presenters, leaves first, and the session with the application
			super.release();
		} finally {
			if (locked) {
				this.presenterLock.unlock();
			}
		}
	}

	// :: Views

	/**
	 * The view that draws the scope, made (on the UI thread) the first time it is asked for: from then on, a change in
	 * the scope redraws that view. {@code null} for no scope.
	 */
	@Override
	public AbstractViewSwt viewOf(Scope scope) {
		if (scope == null) {
			return null;
		}
		var existing = this.viewIfAny(scope);
		if (existing != null) {
			return existing;
		}
		var factory = this.factories.get(scope.getClass());
		if (factory == null) {
			throw new IllegalStateException("No view registered for scope " + scope.getClass().getName());
		}
		// Made outside the lock: the factory may wait for the UI thread
		var made = factory.apply(scope);
		synchronized (this.views) {
			existing = this.views.get(scope);
			if (existing == null) {
				this.views.put(scope, made);
				this.scopes.put(made, scope);
			}
		}
		if (existing != null) {
			// Someone else made it first
			made.release();
			return existing;
		}
		scope.setUpdater(made.updater);
		return made;
	}

	private AbstractViewSwt viewIfAny(Scope scope) {
		synchronized (this.views) {
			return this.views.get(scope);
		}
	}

	/** No view holds this one any more: it is released. */
	@Override
	public void viewLeft(AbstractViewSwt view) {
		view.release();
	}

	/** A dialog's scope belongs to no presenter: it is live while it is the dialog on screen. */
	@Override
	public boolean drawsLiveScope(AbstractViewSwt view) {
		Scope scope;
		synchronized (this.views) {
			scope = this.scopes.get(view);
		}
		if (scope != null && scope == this.getDialogs().current()) {
			return true;
		}
		return LiveScopes.isLive(scope, this.presenterMap.values());
	}

	@Override
	public void forgetView(AbstractViewSwt view) {
		Scope scope;
		synchronized (this.views) {
			scope = this.scopes.remove(view);
			if (scope != null) {
				this.views.remove(scope);
			}
		}
		if (scope != null) {
			scope.clearUpdater(view.updater);
		}
		this.dirtyViewMap.remove(view.instanceId(), view);
		this.failingViews.remove(view);
	}

	/** The views drawing a scope now. */
	public List<AbstractViewSwt> liveViews() {
		synchronized (this.views) {
			return new ArrayList<>(this.views.values());
		}
	}

	@Override
	public void updateHistory() {
		// The host draws the root presenter's scope; each view asks for the views of the scopes it holds
		var rootPresenter = this.getRootPresenter();
		if (rootPresenter != null) {
			this.viewOf(rootPresenter.scope);
		}
		this.historyDirty = true;
	}

	public void markAllViewsDirty() {
		for (var view : this.liveViews()) {
			this.markDirty(view);
		}
	}

	private void flushHistory() {
		if (!this.historyDirty) {
			return;
		}
		var storage = clientPersistentStore();
		if (storage == null) {
			return;
		}
		if (!this.presenterLock.tryLock()) {
			return;
		}
		String intentStr;
		try {
			// Cleared under the lock, before publishing: a change an action makes later marks it again
			this.historyDirty = false;
			var intent = this.newIntent();
			for (var presenter : this.presenterMap.values()) {
				presenter.publishParameters(intent);
			}
			intentStr = intent.toString();
		} catch (RuntimeException e) {
			LOG.error("Failed to publish the intent", e);
			return;
		} finally {
			this.presenterLock.unlock();
		}

		if (!intentStr.equals(this.lastIntent)) {
			this.lastIntent = intentStr;
			try {
				storage.set("session.intent", intentStr);
			} catch (RuntimeException e) {
				LOG.error("Failed to persist intent: " + e.getMessage());
			}
		}
	}

	@Override
	public String b64Cipher(String text) {
		throw new AssertionError("not implemented");
	}

	/** None: the application is its own client, on this machine. */
	@Override
	public String getClientAddress() {
		return null;
	}

	private final InMemoryClientStorage sessionStore = new InMemoryClientStorage();
	private final ClientStorage persistentStore = new WorkdirClientStorage(
			new PreferencesClientStorage(StoreSwtApplication.class), StoreConfig.getWorkDir());

	public ClientStorage clientSessionStore() {
		return sessionStore;
	}

	@Override
	public ClientStorage clientPersistentStore() {
		return persistentStore;
	}

	public void markDirty(AbstractViewSwt view) {
		if (view.isReleased()) {
			return;
		}
		if (this.dirtyViewMap.putIfAbsent(view.instanceId(), view) == null) {
			view.dirtyTimestamp = System.nanoTime();
		}
	}

	private void flushDirtyViews() {
		if (this.dirtyViewMap.isEmpty()) {
			return;
		}

		// Use tryLock to avoid blocking the UI thread while presenter is working
		if (!this.presenterLock.tryLock()) {
			return;
		}
		try {
			// One paint cycle: the presenters commit their computed state, then the dirty views redraw
			this.commitComputedState();
			var threshold = System.nanoTime() - (FRAME_INTERVAL_MS * 1_000_000L);
			var iterator = this.dirtyViewMap.values().iterator();
			while (iterator.hasNext()) {
				var view = iterator.next();
				if (view.dirtyTimestamp <= threshold) {
					iterator.remove();
					this.drawView(view);
				}
			}
		} finally {
			this.presenterLock.unlock();
		}
	}

	/**
	 * Draws one view; a failure is logged and alerted, and the other views still draw. A view that fails again is
	 * alerted only the first time: the alert redraws the root, which would otherwise alert again on every frame.
	 */
	private void drawView(AbstractViewSwt view) {
		try {
			view.performUpdate();
			this.failingViews.remove(view);
		} catch (RuntimeException caught) {
			if (this.failingViews.add(view)) {
				this.alertUnexpectedError(LOG, "Drawing " + view.instanceId(), caught);
			} else {
				LOG.error("Drawing " + view.instanceId() + " failed again", caught);
			}
		}
	}

	/** Alerts a failure the UI thread caught outside a drawing (a listener), through the presenter thread. */
	public void alertFromUiThread(String context, Throwable caught) {
		LOG.error(context, caught);
		if (!this.presenterExecutor.isShutdown()) {
			this.runPresenterAction(() -> this.alertUnexpectedError(LOG, context, caught));
		}
	}

	/** A file of the computer's the user chose, kept for a presenter to read: its bytes are read when it asks. */
	ChosenFile keepClientFile(Path path) {
		try {
			var type = Files.probeContentType(path);
			return keepClientFile(path.getFileName().toString(), type != null ? type : "", Files.size(path),
					() -> Files.readAllBytes(path));
		} catch (IOException e) {
			throw new IllegalArgumentException("cannot read " + path, e);
		}
	}
}
