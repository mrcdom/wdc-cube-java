package br.com.wdc.store.persistence.impl;

import java.sql.Connection;
import java.time.Duration;
import java.util.function.Function;

import javax.sql.DataSource;

import org.jooq.ConnectionProvider;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.conf.RenderNameCase;
import org.jooq.conf.Settings;
import org.jooq.impl.DSL;
import org.jooq.impl.DefaultConfiguration;
import org.jooq.impl.DefaultConnectionProvider;

import br.com.wdc.framework.auth.AuthSettings;
import br.com.wdc.framework.auth.AuthenticationServiceImpl;
import br.com.wdc.framework.auth.SessionEvents;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.jooq.DataGuardListener;
import br.com.wdc.framework.jooq.TransactionAwareConnectionProvider;
import br.com.wdc.framework.persistence.transaction.TransactionServiceImpl;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.domain.StoreTransactions;
import br.com.wdc.store.domain.product.ProductRepository;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemRepository;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.repository.ProductRepositoryImpl;
import br.com.wdc.store.persistence.impl.repository.PurchaseItemRepositoryImpl;
import br.com.wdc.store.persistence.impl.repository.PurchaseRepositoryImpl;
import br.com.wdc.store.persistence.impl.repository.UserRepositoryImpl;
import br.com.wdc.store.persistence.impl.security.StoreAuthUsers;
import br.com.wdc.store.persistence.impl.security.StoreSecurityMeters;

public class StoreRepositoryBootstrap {

    private StoreRepositoryBootstrap() {
        super();
    }

    /**
     * Initializes repositories without security (for tests or local views), over the module's {@code dataSource}.
     */
    public static void initialize(DataSource dataSource, Defer cleanUp) {
        initialize(dataSource, false, cleanUp);
    }

    /**
     * Initializes repositories without security, with optional SQL logging.
     *
     * @param dataSource DataSource of <b>this module</b> (injected by the composition root)
     * @param logSql     if {@code true}, jOOQ logs the executed SQL via SLF4J (DEBUG level)
     */
    public static void initialize(DataSource dataSource, boolean logSql, Defer cleanUp) {
        initialize(dataSource, logSql, SQLDialect.H2, cleanUp);
    }

    /**
     * Initializes repositories without security, with an explicit dialect.
     *
     * @param dataSource DataSource of <b>this module</b> — used both by the {@code DSLContext} and by the
     *                   module's {@code TransactionService}
     * @param logSql     if {@code true}, jOOQ logs the executed SQL via SLF4J (DEBUG level)
     * @param dialect    SQL dialect to use (e.g. {@link SQLDialect#H2}, {@link SQLDialect#POSTGRES})
     */
    public static void initialize(DataSource dataSource, boolean logSql, SQLDialect dialect, Defer cleanUp) {
        // TransactionScope-aware DSLContext: inside a transaction, queries use the scope's connection
        // (same physical transaction); outside it, a standalone pool connection (autocommit). Applies to JDBC and JTA.
        StoreDSLContext.BEAN.set(dslOver(new TransactionAwareConnectionProvider(dataSource), dialect, logSql));

        UserRepository.BEAN.set(new UserRepositoryImpl());
        ProductRepository.BEAN.set(new ProductRepositoryImpl());
        PurchaseRepository.BEAN.set(new PurchaseRepositoryImpl());
        PurchaseItemRepository.BEAN.set(new PurchaseItemRepositoryImpl());

        // The module's TransactionService, bound to this module's DataSource (not to a shared global one).
        StoreTransactions.BEAN.set(new TransactionServiceImpl(() -> dataSource));

        cleanUp.push(() -> {
            StoreTransactions.BEAN.set(null);
            StoreDSLContext.BEAN.set(null);
            UserRepository.BEAN.set(null);
            ProductRepository.BEAN.set(null);
            PurchaseRepository.BEAN.set(null);
            PurchaseItemRepository.BEAN.set(null);
        });
    }

    /**
     * Runs {@code work} with the Store's repositories writing over {@code connection}, and no other: the seed
     * ({@code DBReset}) writes the demo data through the same rules as the application (the description's sanitizing,
     * the checks of the password's verifier and of the login), into the database it was handed, which may not be the one
     * {@link #initialize} bound. The context is the work's own ({@link StoreDSLContext#over}): what runs on another
     * thread meanwhile still writes through the module's. The connection is neither committed nor closed here: it is
     * the caller's.
     */
    public static <T> T overConnection(Connection connection, SQLDialect dialect, Function<SeedRepositories, T> work) {
        var dsl = dslOver(new DefaultConnectionProvider(connection), dialect, false);
        return StoreDSLContext.over(dsl, () -> work.apply(new SeedRepositories(new UserRepositoryImpl(),
                new ProductRepositoryImpl(), new PurchaseRepositoryImpl(), dsl)));
    }

    /** The repositories {@link #overConnection} hands its work, and the context they write with. */
    public record SeedRepositories(UserRepository users, ProductRepository products, PurchaseRepository purchases,
            DSLContext dsl) {
    }

    /**
     * The module's {@code DSLContext} over {@code provider}. Every statement goes through the data guard: values no
     * column can hold are refused, and a change the data refuses is the request's fault (see DataGuardListener).
     */
    private static DSLContext dslOver(ConnectionProvider provider, SQLDialect dialect, boolean logSql) {
        var settings = new Settings()
                .withExecuteLogging(logSql);
        if (dialect == SQLDialect.POSTGRES) {
            // The jOOQ-generated classes reference schema "PUBLIC" (from H2 codegen).
            // PostgreSQL treats quoted identifiers as case-sensitive, so "PUBLIC" != "public".
            // Disabling schema rendering removes the prefix entirely; PostgreSQL resolves
            // tables through search_path (default: public).
            settings = settings.withRenderSchema(false);
            // H2 codegen produces uppercase names ("EN_USER"). PostgreSQL folds unquoted DDL
            // identifiers to lowercase (en_user). Rendering in lowercase makes jOOQ emit
            // "en_user" which matches the actual stored name.
            settings = settings.withRenderNameCase(RenderNameCase.LOWER);
        }
        return DSL.using(new DefaultConfiguration()
                .set(provider)
                .set(dialect)
                .set(settings)
                .set(new DataGuardListener()));
    }

    /**
     * Enables security: initializes the {@link AuthenticationService} for JWT authentication.
     * <p>
     * What each requester may do with the data is decided in each action's implementation.
     * <p>
     * Must be called <b>after</b> {@link #initialize()}.
     *
     * @param jwtSecret secret for JWT signing
     */
    /**
     * What sign-in and sessions run on: the store's users and module, the host's scheduler, its meters, and how long a
     * refresh token renews ({@code [security] refreshTokenTtlDays}).
     */
    public static AuthSettings authSettings(String jwtSecret, ScheduledExecutor scheduler) {
        return new AuthSettings(new StoreAuthUsers(), jwtSecret, StoreDSLContext::current, scheduler)
                .withRefreshTokenTtl(Duration.ofDays(StoreConfig.getRefreshTokenTtlDays()))
                .withMeters(new StoreSecurityMeters());
    }

    public static void initializeSecurity(String jwtSecret, ScheduledExecutor scheduler, Defer cleanUp) {
        initializeSecurity(jwtSecret, scheduler, SessionEvents.NONE, cleanUp);
    }

    /**
     * The sign-in and the sessions, with {@code events} telling the other backend instances of the sessions that change
     * here, and this one of theirs. The expired rows are evicted on {@code scheduler}; {@code cleanUp} stops that.
     */
    public static void initializeSecurity(String jwtSecret, ScheduledExecutor scheduler, SessionEvents events,
            Defer cleanUp) {
        var service = new AuthenticationServiceImpl(authSettings(jwtSecret, scheduler)
                .withEvents(events));
        AuthenticationService.BEAN.set(service);
        cleanUp.push(() -> {
            service.close();
            AuthenticationService.BEAN.set(null);
        });
    }

}
