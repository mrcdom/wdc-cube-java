package br.com.wdc.store.api.impl;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.domain.security.AuthenticationService;

import br.com.wdc.framework.api.server.ApiAuthenticator;
import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.store.api.impl.product.ProductApiImpls;
import br.com.wdc.store.api.impl.purchase.PurchaseApiImpls;
import br.com.wdc.store.api.impl.session.SessionApiImpls;
import br.com.wdc.store.domain.StoreTransactions;

/**
 * The implementation of each action of the store's API, registered subject by subject ({@code XxxApiImpls} in each
 * package of {@code api.impl}). A new action goes in its subject's; the start checks the list.
 */
public final class StoreApiImpls {

    private StoreApiImpls() {
        // prevent instantiation
    }

    /**
     * The registry of the running server, once {@link #start} ran: the web server publishes its actions, and the
     * presenters that run in the same process call them directly.
     */
    public static final AtomicReference<ApiRegistry> REGISTRY = new AtomicReference<>();

    /**
     * Starts the store's actions in this process: records them, binds each to its implementation for the presenters
     * that run here, and keeps the registry in {@link #REGISTRY}; {@code cleanUp} undoes it. The user of an access token
     * is the {@link AuthenticationService}'s.
     */
    public static ApiRegistry start(Defer cleanUp) {
        var registry = registry(token -> {
            var service = AuthenticationService.BEAN.get();
            return service == null ? null : service.resolveToken(token);
        });
        registry.start();
        registry.bindLocal();
        REGISTRY.set(registry);
        cleanUp.push(() -> {
            REGISTRY.set(null);
            registry.unbindLocal();
        });
        return registry;
    }

    /** A registry with every action of the store, not started. */
    public static ApiRegistry registry(ApiAuthenticator authenticator) {
        var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator);
        ProductApiImpls.register(registry);
        PurchaseApiImpls.register(registry);
        SessionApiImpls.register(registry);
        return registry;
    }

}
