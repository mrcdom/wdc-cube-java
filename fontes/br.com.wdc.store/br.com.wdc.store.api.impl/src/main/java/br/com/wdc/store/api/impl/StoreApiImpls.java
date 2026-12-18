package br.com.wdc.store.api.impl;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.domain.security.AuthenticationService;

import br.com.wdc.framework.api.server.ApiAuthenticator;
import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.store.api.impl.product.ProductImageQueryImpl;
import br.com.wdc.store.api.impl.product.ProductListQueryImpl;
import br.com.wdc.store.api.impl.product.ProductPricesQueryImpl;
import br.com.wdc.store.api.impl.product.ProductQueryImpl;
import br.com.wdc.store.api.impl.purchase.PurchaseCreateImpl;
import br.com.wdc.store.api.impl.purchase.PurchasesPageQueryImpl;
import br.com.wdc.store.api.impl.purchase.ReceiptQueryImpl;
import br.com.wdc.store.api.impl.session.SessionQueryImpl;
import br.com.wdc.store.api.impl.session.SessionRenewImpl;
import br.com.wdc.store.api.impl.session.SessionResumeImpl;
import br.com.wdc.store.api.impl.session.SignInChallengeImpl;
import br.com.wdc.store.api.impl.session.SignInImpl;
import br.com.wdc.store.api.impl.session.SignOutImpl;
import br.com.wdc.store.api.product.ProductImageQuery;
import br.com.wdc.store.api.product.ProductListQuery;
import br.com.wdc.store.api.product.ProductPricesQuery;
import br.com.wdc.store.api.product.ProductQuery;
import br.com.wdc.store.api.purchase.PurchaseCreate;
import br.com.wdc.store.api.purchase.PurchasesPageQuery;
import br.com.wdc.store.api.purchase.ReceiptQuery;
import br.com.wdc.store.api.session.SessionQuery;
import br.com.wdc.store.api.session.SessionRenew;
import br.com.wdc.store.api.session.SessionResume;
import br.com.wdc.store.api.session.SignIn;
import br.com.wdc.store.api.session.SignInChallenge;
import br.com.wdc.store.api.session.SignOut;
import br.com.wdc.store.domain.StoreTransactions;

/** The implementation of each action of the store's API. A new action goes here; the start checks the list. */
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
        return new ApiRegistry(StoreTransactions.BEAN::get, authenticator)
                .register(ProductListQuery.class, new ProductListQueryImpl())
                .register(ProductQuery.class, new ProductQueryImpl())
                .register(ProductPricesQuery.class, new ProductPricesQueryImpl())
                .register(ProductImageQuery.class, new ProductImageQueryImpl())
                .register(PurchaseCreate.class, new PurchaseCreateImpl())
                .register(PurchasesPageQuery.class, new PurchasesPageQueryImpl())
                .register(ReceiptQuery.class, new ReceiptQueryImpl())
                .register(SignInChallenge.class, new SignInChallengeImpl())
                .register(SignIn.class, new SignInImpl())
                .register(SessionResume.class, new SessionResumeImpl())
                .register(SessionRenew.class, new SessionRenewImpl())
                .register(SignOut.class, new SignOutImpl())
                .register(SessionQuery.class, new SessionQueryImpl());
    }

}
