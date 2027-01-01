package br.com.wdc.store.test.mock;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.apache.commons.lang3.NotImplementedException;

import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.CubePresenter;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.test.TestDialogs;
import br.com.wdc.framework.cube.test.TestHost;
import br.com.wdc.framework.cube.test.TestViews;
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

/**
 * The store with no view and no server: its client is a {@link TestHost} (the calls off the turn, the history, the
 * storages, a fixed clock and locale), and each scope is drawn by a view mock, made the first time a test asks for it.
 */
public class StoreApplicationMock extends StoreApplication {

    /** The client: what is held, the history, the storages. */
    public final TestHost host = new TestHost(this, StoreApplicationMock::decipher);

    /** The view mock of each scope class: the presenters', the segments' and the rows'. */
    private final TestViews<AbstractViewMock<?>> views = new TestViews<AbstractViewMock<?>>()
            .register(RootScope.class, s -> new RootViewMock(this, s))
            .register(LoginScope.class, s -> new LoginViewMock(this, s))
            .register(HomeScope.class, s -> new HomeViewMock(this, s))
            .register(ProductScope.class, s -> new ProductViewMock(this, s))
            .register(CartScope.class, s -> new CartViewMock(this, s))
            .register(ReceiptScope.class, s -> new ReceiptViewMock(this, s))
            .register(CartScope.CartItemScope.class, s -> new CartItemViewMock(this, s))
            .register(HomeScope.ProductsPanelScope.class, s -> new ProductsPanelViewMock(this, s))
            .register(HomeScope.PurchasesPanelScope.class, s -> new PurchasesPanelViewMock(this, s));

    /** The presenters run the store's actions as the test environment that runs gives them. */
    public StoreApplicationMock() {
        this((ActionsOf) TestEnvironment::actions);
    }

    /**
     * The presenters run the store's actions through {@code actionsOf}, given the application's client address, its
     * client's locale and its clock.
     */
    public StoreApplicationMock(ActionsOf actionsOf) {
        super(actionsOf);
        this.useHost(this.host);
    }

    /**
     * A value a test sends ciphered ({@code FormParam.ciphered}) goes in Base64, and this reads it back: a presenter
     * that takes the value without deciphering it gets the Base64 text, and its test fails.
     */
    private static String decipher(String b64Text) {
        return new String(Base64.getDecoder()
                .decode(b64Text), StandardCharsets.UTF_8);
    }

    /** The view that draws the scope, made the first time a test asks for it; {@code null} for no scope. */
    public AbstractViewMock<?> viewOf(Scope scope) {
        return this.views.viewOf(scope);
    }

    /** From now on, the calls off the turn wait for the test ({@link TestHost#hold}). */
    public void holdOffTurn() {
        this.host.hold();
    }

    /** Runs the held call at {@code index} on the caller's thread ({@link TestHost#runHeld}). */
    public void runHeld(int index) {
        this.host.runHeld(index);
    }

    /** Runs the held call at {@code index} off the turn of the actions, and waits for it. */
    public void runHeldOffTurn(int index) throws InterruptedException {
        this.host.runHeldOffTurn(index);
    }

    /** The place of the last navigation accepted. */
    public CubePlace lastPlace() {
        return getLastPlace();
    }

    /** The presenter now at {@code place}, or {@code null}. */
    public CubePresenter presenterAt(CubePlace place) {
        return this.presenterMap.get(place.getId());
    }

    /** Answers the confirmation on screen, as the user would. */
    public void answer(boolean yes) {
        TestDialogs.answer(this.getDialogs(), yes);
    }

    /** Closes the alert on screen, as the user would. */
    public void closeAlert() {
        TestDialogs.closeAlert(this.getDialogs());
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
    public String b64Cipher(String text) {
        throw new NotImplementedException();
    }
}
