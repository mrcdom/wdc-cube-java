package br.com.wdc.store.api.impl;

import java.time.Clock;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.server.ApiAuthenticator;
import br.com.wdc.framework.api.server.ApiLocales;
import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.framework.api.server.LocalActionRunner;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.store.api.StoreApi;
import br.com.wdc.store.api.impl.product.ProductApiImpls;
import br.com.wdc.store.api.impl.purchase.PurchaseApiImpls;
import br.com.wdc.framework.auth.api.SessionApiImpls;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.domain.StoreTransactions;
import br.com.wdc.store.i18n.StoreMessages;

/**
 * The implementation of each action of the store's API, registered subject by subject ({@code XxxApiImpls} in each
 * package of {@code api.impl}) against its action's {@code CONTRACT}. A new action goes in {@link StoreApi#ALL} and in
 * its subject's; the start checks that the server does exactly the actions declared there.
 */
public final class StoreApiImpls {

    private StoreApiImpls() {
        // prevent instantiation
    }

    /**
     * The registry of the running server, once {@link #start} ran: the web server publishes its actions, and the
     * presentations that run in the same process run them through {@link #actions}.
     */
    public static final AtomicReference<ApiRegistry> REGISTRY = new AtomicReference<>();

    /**
     * Starts the store's actions in this process and keeps the registry in {@link #REGISTRY}; {@code cleanUp} undoes
     * it. The user of an access token is the {@link AuthenticationService}'s.
     */
    public static ApiRegistry start(Defer cleanUp) {
        var registry = registry(token -> {
            var service = AuthenticationService.BEAN.get();
            return service == null ? null : service.resolveToken(token);
        });
        REGISTRY.set(registry);
        cleanUp.push(() -> REGISTRY.compareAndSet(registry, null));
        return registry;
    }

    /** A registry with every action of the store, started: it does exactly {@link StoreApi#ALL}. */
    public static ApiRegistry registry(ApiAuthenticator authenticator) {
        var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator);
        ProductApiImpls.register(registry);
        PurchaseApiImpls.register(registry);
        SessionApiImpls.register(registry, StoreConfig::getAuthRequestsPerMinute);
        registry.requireExactly(StoreApi.ALL);
        // an action reads the client's language among the catalog's, and its time zone, or the server's defaults
        registry.invoker()
                .setLocales(ApiLocales.of(StoreMessages.DEFAULT_LANGUAGE, StoreMessages.LANGUAGES));
        return registry;
    }

    /**
     * The actions of a presentation that runs in this process, for the user of {@code session}: each runs its
     * implementation here, with no network between. The server must have started ({@link #start}) by the time the
     * first action runs. No address is counted: the presentation has no client elsewhere.
     */
    public static ActionRunner actions(ApiSession session) {
        return actions(session, () -> null);
    }

    /**
     * {@link #actions(ApiSession)}, for a presentation whose client is elsewhere (a remote view): what an action counts
     * per address (the sign-in's limit) counts {@code clientAddress}, asked at each call; {@code null} counts nothing.
     */
    public static ActionRunner actions(ApiSession session, Supplier<String> clientAddress) {
        return actions(session, clientAddress, () -> ClientLocale.UNKNOWN);
    }

    /**
     * {@link #actions(ApiSession, Supplier)}, with the client's language and time zone, asked at each call: what an
     * action reads in its context ({@code ApiContext.language()}, {@code zone()}).
     */
    public static ActionRunner actions(ApiSession session, Supplier<String> clientAddress,
            Supplier<ClientLocale> locale) {
        return actions(session, clientAddress, locale, () -> null);
    }

    /**
     * {@link #actions(ApiSession, Supplier, Supplier)}, at the application's clock, asked at each call: an action's
     * "now" and "today" ({@code ApiContext.clock()}) are the presentation's, a test's fixed moment included;
     * {@code null} for the server's.
     */
    public static ActionRunner actions(ApiSession session, Supplier<String> clientAddress,
            Supplier<ClientLocale> locale, Supplier<Clock> clock) {
        return new ActionRunner() {
            @Override
            public <O> O run(ApiAction<O> action) {
                return runner().run(action);
            }

            @Override
            public <O, P> O run(ApiAction.Reporting<O, P> action, ProgressSink<? super P> progress) {
                return runner().run(action, progress);
            }

            private LocalActionRunner runner() {
                var registry = Objects.requireNonNull(REGISTRY.get(), "The store's actions have not started");
                return new LocalActionRunner(registry.invoker(), session, false, clientAddress, locale, clock);
            }
        };
    }

}
