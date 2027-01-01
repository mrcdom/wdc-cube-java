package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.function.Registration;
import br.com.wdc.framework.commons.function.ThrowingRunnable;
import br.com.wdc.framework.cube.UndoProbe;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.presentation.presenter.restricted.cart.CartManager;
import br.com.wdc.store.presentation.presenter.restricted.home.HomeKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.CartViewMock;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.mock.viewimpl.ProductViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * The cart's message timer starts only once the navigation that showed the message is accepted, and goes with the
 * cart; a purchase is made whatever its listeners do.
 */
public class CartTimerAndListenersTest extends BasePresentationTest {

    /** The timers asked for, none of which fires: the test decides. */
    static final class Timers implements ScheduledExecutor {

        final List<Boolean> removed = new ArrayList<>();

        private Registration recorded() {
            var index = this.removed.size();
            this.removed.add(false);
            return () -> this.removed.set(index, true);
        }

        @Override
        public Registration execute(ThrowingRunnable command) {
            return Registration.noop();
        }

        @Override
        public Registration schedule(ThrowingRunnable command, Duration delay) {
            return recorded();
        }

        @Override
        public Registration scheduleAtFixedRate(ThrowingRunnable command, Duration initialDelay, Duration period) {
            return Registration.noop();
        }

        @Override
        public Registration scheduleWithFixedDelay(ThrowingRunnable command, Duration initialDelay, Duration delay) {
            return Registration.noop();
        }
    }

    private HomeViewMock signIn() {
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();
        LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get())).scope.onEnter.run("jdoe", "jdoe");
        return HomeViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
    }

    private CartViewMock addToCart(HomeViewMock homeView, long productId, int quantity) {
        homeView.getProductsPanelScope().onOpenProduct.run(productId);
        var productView = ProductViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
        productView.scope.onAddToCart.run(quantity);
        return CartViewMock.cast(this.app.viewOf(homeView.scope.content.get()));
    }

    @Test
    public void theMessageTimer_startsOnceTheNavigationIsAccepted_andGoesWithTheCart() {
        var homeView = signIn();
        var timers = new Timers();
        var previous = ScheduledExecutor.BEAN.getAndSet(timers);
        try {
            // each navigation is first tried and undone: a timer started inside it would start twice
            var probe = UndoProbe.install(this.app);
            var cartView = addToCart(homeView, DBReset.WILSON_BALL_ID, CartManager.MAX_QUANTITY + 1);
            probe.assertUndoable();
            probe.uninstall();

            assertEquals("the cart says the quantity was limited", 8, cartView.scope.error.code());
            assertEquals("one timer, for the navigation accepted", List.of(false), timers.removed);

            new HomeKeys(this.app).flip();

            assertEquals("released with the cart", List.of(true), timers.removed);
        } finally {
            ScheduledExecutor.BEAN.set(previous);
        }
    }

    /** A change of quantity accepted takes back the clear an earlier message asked for: a new one keeps its time. */
    @Test
    public void aQuantityAccepted_takesBackThePendingClear() {
        var homeView = signIn();
        var timers = new Timers();
        var previous = ScheduledExecutor.BEAN.getAndSet(timers);
        try {
            var cartView = addToCart(homeView, DBReset.WILSON_BALL_ID, CartManager.MAX_QUANTITY + 1);
            assertEquals("the message's clear is pending", List.of(false), timers.removed);

            cartView.scope.rows.get()
                    .get(0).onModifyQuantity.run(2);

            assertEquals("no message", 0, cartView.scope.error.code());
            assertEquals("its clear taken back", List.of(true), timers.removed);
        } finally {
            ScheduledExecutor.BEAN.set(previous);
        }
    }

    /** What the cart answers is a copy: a later change does not reach it. */
    @Test
    public void theItemsRead_doNotChangeWithTheCart() {
        var homeView = signIn();
        addToCart(homeView, DBReset.WILSON_BALL_ID, 1);
        var cart = this.app.getCart();
        var read = cart.getCartItems();

        cart.modifyProductQuantity(DBReset.WILSON_BALL_ID, 3);

        assertEquals(1, read.get(0).quantity);
        assertEquals(3, cart.getCartItems()
                .get(0).quantity);
    }

    @Test
    public void aListenerThatFails_leavesThePurchaseMade_andTheOthersTold() {
        var homeView = signIn();
        addToCart(homeView, DBReset.WILSON_BALL_ID, 1);
        var cart = this.app.getCart();
        var told = new ArrayList<String>();
        cart.addCommitListener(() -> {
            throw new IllegalStateException("a listener that fails");
        });
        cart.addCommitListener(() -> told.add("commit"));
        cart.addChangeListener(() -> {
            throw new IllegalStateException("another that fails");
        });
        cart.addChangeListener(() -> told.add("change"));

        var purchaseId = cart.commit(this.app.actions());

        assertNotNull("the purchase is made", purchaseId);
        assertTrue(told.toString(), told.contains("commit"));
        assertTrue(told.toString(), told.contains("change"));
        assertEquals("the cart is empty", 0, cart.getSize());
    }
}
