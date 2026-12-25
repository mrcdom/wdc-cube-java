package br.com.wdc.store.test.mock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;

import org.apache.commons.lang3.NotImplementedException;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.storage.InMemoryClientStorage;
import br.com.wdc.framework.cube.CubePresenter;
import br.com.wdc.framework.cube.AlertScope;
import br.com.wdc.framework.cube.ConfirmScope;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.store.presentation.StoreApplication;
import br.com.wdc.store.presentation.presenter.RootScope;
import br.com.wdc.store.presentation.presenter.open.login.LoginScope;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartScope;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeScope;
import br.com.wdc.store.presentation.presenter.restricted.products.ProductScope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptScope;
import br.com.wdc.store.test.mock.viewimpl.AbstractViewMock;
import br.com.wdc.store.test.mock.viewimpl.CartItemViewMock;
import br.com.wdc.store.test.mock.viewimpl.CartViewMock;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductsPanelViewMock;
import br.com.wdc.store.test.mock.viewimpl.PurchasesPanelViewMock;
import br.com.wdc.store.test.mock.viewimpl.ReceiptViewMock;
import br.com.wdc.store.test.mock.viewimpl.RootViewMock;
import br.com.wdc.store.test.util.TestEnvironment;

public class StoreApplicationMock extends StoreApplication {

    /** The view of each scope class: the presenters', the segments' and the rows'. */
    private static final Map<Class<?>, BiFunction<StoreApplicationMock, Scope, AbstractViewMock<?>>> VIEWS = Map.of(
            RootScope.class, (app, s) -> new RootViewMock(app, (RootScope) s),
            LoginScope.class, (app, s) -> new LoginViewMock(app, (LoginScope) s),
            HomeScope.class, (app, s) -> new HomeViewMock(app, (HomeScope) s),
            ProductScope.class, (app, s) -> new ProductViewMock(app, (ProductScope) s),
            CartScope.class, (app, s) -> new CartViewMock(app, (CartScope) s),
            ReceiptScope.class, (app, s) -> new ReceiptViewMock(app, (ReceiptScope) s),
            CartScope.CartItemScope.class, (app, s) -> new CartItemViewMock(app, (CartScope.CartItemScope) s),
            HomeScope.ProductsPanelScope.class, (app, s) -> new ProductsPanelViewMock(app, (HomeScope.ProductsPanelScope) s),
            HomeScope.PurchasesPanelScope.class, (app, s) -> new PurchasesPanelViewMock(app, (HomeScope.PurchasesPanelScope) s));

    /** The presenters run the store's actions as the test environment that runs gives them. */
    public StoreApplicationMock() {
        super((session, clientAddress, locale) -> TestEnvironment.actions(session));
    }

    /** The presenters run the store's actions through {@code actionsOf}. */
    public StoreApplicationMock(Function<ApiSession, ActionRunner> actionsOf) {
        super((session, clientAddress, locale) -> actionsOf.apply(session));
    }

    /** The presenters run the store's actions through {@code actionsOf}, given the application's client address. */
    public StoreApplicationMock(ActionsOf actionsOf) {
        super(actionsOf);
    }

    /** The views made so far; weak on the scope, so a scope that went away takes its view with it. */
    private final Map<Scope, AbstractViewMock<?>> views = Collections.synchronizedMap(new WeakHashMap<>());

    /** The view that draws the scope, made the first time a test asks for it; {@code null} for no scope. */
    public AbstractViewMock<?> viewOf(Scope scope) {
        if (scope == null) {
            return null;
        }
        return this.views.computeIfAbsent(scope, s -> {
            var factory = VIEWS.get(s.getClass());
            if (factory == null) {
                throw new IllegalStateException("No view mock for scope " + s.getClass().getName());
            }
            return factory.apply(this, s);
        });
    }

    /** The calls off the turn held since {@link #holdOffTurn()}; {@code null} while they run at once. */
    private List<Runnable> heldOffTurn;

    /**
     * A load off the turn runs at once, on the caller's thread: the tests see its answer when the action returns. Once
     * {@link #holdOffTurn()} is called, it is held instead, for the test to run ({@link #runHeld}).
     */
    @Override
    protected void startOffTurn(Runnable call) {
        var held = this.heldOffTurn;
        if (held != null) {
            held.add(call);
            return;
        }
        call.run();
    }

    /** From now on, the calls off the turn wait for the test, which runs them in the order it chooses. */
    public void holdOffTurn() {
        this.heldOffTurn = Collections.synchronizedList(new ArrayList<>());
    }

    /** Runs the held call at {@code index} on the caller's thread: from inside another held call, or from a test's. */
    public void runHeld(int index) {
        this.heldOffTurn.get(index)
                .run();
    }

    /** Runs the held call at {@code index} on a thread of its own, off the turn of the actions, and waits for it. */
    public void runHeldOffTurn(int index) throws InterruptedException {
        var thread = new Thread(this.heldOffTurn.get(index), "held-off-turn");
        thread.start();
        thread.join();
    }

    /** The tests start from the root presenter's scope; every other view is asked for from the scope that holds it. */
    /** The presenter now at {@code place}, or {@code null}. */
    /** The place of the last navigation accepted. */
    public br.com.wdc.framework.cube.CubePlace lastPlace() {
        return getLastPlace();
    }

    public CubePresenter presenterAt(br.com.wdc.framework.cube.CubePlace place) {
        return this.presenterMap.get(place.getId());
    }

    /** Answers the confirmation on screen, as the user would. */
    public void answer(boolean yes) {
        var dialog = this.getDialogs().current();
        if (!(dialog instanceof ConfirmScope<?> confirm)) {
            throw new AssertionError("no confirmation on screen, but " + dialog);
        }
        (yes ? confirm.onYes : confirm.onNo).run();
    }

    /** Closes the alert on screen, as the user would. */
    public void closeAlert() {
        var dialog = this.getDialogs().current();
        if (!(dialog instanceof AlertScope<?> alert)) {
            throw new AssertionError("no alert on screen, but " + dialog);
        }
        alert.onClose.run();
    }

    public RootViewMock getRootView() {
        var rootPresenter = this.getRootPresenter();
        if (rootPresenter != null && this.viewOf(rootPresenter.scope) instanceof RootViewMock rootView) {
            return rootView;
        } else {
            return null;
        }
    }

    @Override
    public void updateHistory() {
        // NOOP
    }

    @Override
    public String b64Cipher(String text) {
        throw new NotImplementedException();
    }

    @Override
    public String getClientAddress() {
        return null;
    }

    private final InMemoryClientStorage sessionStore    = new InMemoryClientStorage();
    private final InMemoryClientStorage persistentStore = new InMemoryClientStorage();

    @Override
    public ClientStorage clientSessionStore()    { return sessionStore; }

    @Override
    public ClientStorage clientPersistentStore() { return persistentStore; }

}