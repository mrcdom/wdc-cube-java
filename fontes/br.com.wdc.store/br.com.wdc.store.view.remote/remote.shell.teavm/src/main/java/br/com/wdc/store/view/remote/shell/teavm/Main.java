package br.com.wdc.store.view.remote.shell.teavm;

import br.com.wdc.framework.cube.remote.bridge.teavm.EncryptedLocalStorage;
import br.com.wdc.framework.cube.remote.bridge.teavm.ScopeCoordinator;
import br.com.wdc.store.i18n.StoreMessages;
import br.com.wdc.store.view.teavm.commons.I18n;
import br.com.wdc.store.view.teavm.commons.interop.Console;
import br.com.wdc.store.view.remote.shell.teavm.views.RootView;
import br.com.wdc.store.view.remote.shell.teavm.views.browser.BrowserView;
import br.com.wdc.store.view.remote.shell.teavm.views.cart.CartItemView;
import br.com.wdc.store.view.remote.shell.teavm.views.cart.CartView;
import br.com.wdc.store.view.remote.shell.teavm.views.dialog.AlertView;
import br.com.wdc.store.view.remote.shell.teavm.views.dialog.ConfirmView;
import br.com.wdc.store.view.remote.shell.teavm.views.home.HomeView;
import br.com.wdc.store.view.remote.shell.teavm.views.home.ProductsPanelView;
import br.com.wdc.store.view.remote.shell.teavm.views.home.PurchasesPanelView;
import br.com.wdc.store.view.remote.shell.teavm.views.login.LoginView;
import br.com.wdc.store.view.remote.shell.teavm.views.product.ProductView;
import br.com.wdc.store.view.remote.shell.teavm.views.receipt.ReceiptView;

/**
 * Entry point of the TeaVM remote shell application.
 * Connects to remote.host over WebSocket and renders with VDom.
 */
public class Main {

    public static void main(String[] args) {
        try {
            Console.log("WDC Store Remote Shell TeaVM - Initializing...");

            // The language of the texts, picked once from the browser's
            I18n.init();

            // Configure sync namespace — must be before ScopeCoordinator.INSTANCE is used
            ScopeCoordinator.configure("~rt:");

            ScopeCoordinator app = ScopeCoordinator.INSTANCE;

            // What the bridge tells the user when the page stops, in the user's language
            app.outdatedMessage = I18n.text(StoreMessages.CONNECTION_OUTDATED_PAGE);
            app.insecureMessage = I18n.text(StoreMessages.CONNECTION_INSECURE_PAGE);
            app.takenOverMessage = I18n.text(StoreMessages.CONNECTION_REPLACED_PAGE);

            // Register view factories
            app.registerView(BrowserView.VIEW_ID, BrowserView::new);
            app.registerView(RootView.VIEW_ID, RootView::new);
            app.registerView(LoginView.VIEW_ID, LoginView::new);
            app.registerView(HomeView.VIEW_ID, HomeView::new);
            app.registerView(CartView.VIEW_ID, CartView::new);
            app.registerView(CartItemView.VIEW_ID, CartItemView::new);
            app.registerView(ProductView.VIEW_ID, ProductView::new);
            app.registerView(ReceiptView.VIEW_ID, ReceiptView::new);
            app.registerView(ProductsPanelView.VIEW_ID, ProductsPanelView::new);
            app.registerView(PurchasesPanelView.VIEW_ID, PurchasesPanelView::new);
            app.registerView(ConfirmView.VIEW_ID, ConfirmView::new);
            app.registerView(AlertView.VIEW_ID, AlertView::new);

            // Open IndexedDB key + decrypt sec.* cache, then start WebSocket.
            // Each connection starts with the protocol handshake, which agrees on
            // the connection key; requests made before it wait for it.
            EncryptedLocalStorage.initialize(() -> {
                app.start();
                // Loading screen is removed by BrowserView on first render
                Console.log("WDC Store Remote Shell TeaVM - Started.");
            });

        } catch (Exception e) {
            Console.error("FATAL: " + e.getClass().getName() + ": " + e.getMessage());
            showError(e.getClass().getName() + ": " + e.getMessage());
        }
    }

    @org.teavm.jso.JSBody(params = {"msg"}, script = ""
            + "var el = document.getElementById('loading');"
            + "if (el) { el.style.color='red'; el.textContent = 'ERROR: ' + msg; }")
    private static native void showError(String msg);

}
