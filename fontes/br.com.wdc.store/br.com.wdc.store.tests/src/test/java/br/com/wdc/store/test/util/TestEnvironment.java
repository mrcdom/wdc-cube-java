package br.com.wdc.store.test.util;

import java.net.URI;
import java.time.Clock;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import javax.sql.DataSource;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.ActionRunner;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.HttpActionRunner;
import br.com.wdc.framework.api.JdkApiTransport;
import br.com.wdc.framework.api.server.ApiDispatcher;
import br.com.wdc.framework.api.server.ApiTasks;
import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.framework.api.server.javalin.ClientAddress;
import br.com.wdc.framework.api.server.javalin.JavalinApiRoutes;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.cube.session.SessionApplication;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.api.security.CryptoProvider;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.domain.product.ProductRepository;
import br.com.wdc.store.domain.purchase.PurchaseRepository;
import br.com.wdc.store.domain.purchaseitem.PurchaseItemRepository;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.persistence.impl.StoreRepositoryBootstrap;
import br.com.wdc.store.scripts.sgbd.DBCreate;

import io.agroal.api.AgroalDataSource;
import io.agroal.api.configuration.supplier.AgroalDataSourceConfigurationSupplier;
import io.agroal.api.security.NamePrincipal;
import io.agroal.api.security.SimplePassword;
import io.javalin.Javalin;

/**
 * Reusable test environment via {@code @ClassRule}, a host like the others: the database, the authentication service
 * and the store's actions. In LOCAL mode the actions run in this process, as where the presenters run on the server;
 * in REST mode an embedded web server publishes them, and the actions called here go over HTTP to it, as from
 * teavm.web. The repositories are the server's, in both modes: what a test arranges and checks directly.
 */
public class TestEnvironment extends ExternalResource {

    public enum Mode {
        LOCAL, REST
    }

    /** How the clients made in a test run the store's actions: set by the environment that runs. */
    private static final AtomicReference<SessionApplication.ActionsOf> ACTIONS = new AtomicReference<>();

    /** The secret the environment signs the sessions with. */
    public static final String JWT_SECRET = "test-jwt-secret-of-the-store-test-environment";

    private final Mode mode;
    private int authRequestsPerMinute;
    private TrustedProxies trustedProxies = TrustedProxies.NONE;
    private UnaryOperator<DataSource> dataSourceWrapper = UnaryOperator.identity();

    private final Defer cleanUp = new Defer();
    private AgroalDataSource datasource;
    private ScheduledExecutorForTest executor;
    private Javalin javalin;
    private ApiRegistry registry;

    private UserRepository userRepo;
    private ProductRepository productRepo;
    private PurchaseRepository purchaseRepo;
    private PurchaseItemRepository purchaseItemRepo;

    public TestEnvironment(Mode mode) {
        this.mode = mode;
    }

    /**
     * The limit of {@code /api/auth} requests per address and minute; {@code 0} (the tests' default) for none: the
     * tests sign in many times from one address, and only the test of the limit wants it on.
     */
    public TestEnvironment withAuthRequestsPerMinute(int limit) {
        this.authRequestsPerMinute = limit;
        return this;
    }

    /**
     * The proxies in front whose {@code X-Real-IP} names the client, on the REST server (REST mode); none by default,
     * and then the connection's address is the client's.
     */
    public TestEnvironment withTrustedProxies(String... proxies) {
        this.trustedProxies = new TrustedProxies(List.of(proxies));
        return this;
    }

    /** What the repositories and transactions get in place of the pool (a decorator that injects faults, say). */
    public TestEnvironment withDataSource(UnaryOperator<DataSource> wrapper) {
        this.dataSourceWrapper = wrapper;
        return this;
    }

    /** Address of the embedded web server (REST mode); the actions answer at {@code <baseUrl>/api}. */
    public String baseUrl() {
        return "http://127.0.0.1:" + javalin.port();
    }

    /**
     * A runner of the store's actions for a client's session, as the environment that runs gives it: in this process
     * (LOCAL) or over HTTP (REST). With no environment running, in this process ({@link StoreApiImpls#actions}), as
     * {@link BaseBusinessTest} starts them.
     */
    public static ActionRunner actions(ApiSession session) {
        return actions(session, () -> null, () -> ClientLocale.UNKNOWN, () -> null);
    }

    /**
     * {@link #actions(ApiSession)}, for a presentation: with its client's address and locale and its clock, asked at
     * each call, which reach the actions as they would in production.
     */
    public static ActionRunner actions(ApiSession session, Supplier<String> clientAddress, Supplier<ClientLocale> locale,
            Supplier<Clock> clock) {
        var actionsOf = ACTIONS.get();
        return actionsOf != null ? actionsOf.of(session, clientAddress, locale, clock)
                : StoreApiImpls.actions(session, clientAddress, locale, clock);
    }

    /** A runner over HTTP to this environment's server (REST mode), for {@code session}. */
    public ActionRunner restActions(ApiSession session) {
        return new HttpActionRunner(new JdkApiTransport(URI.create(baseUrl() + "/api")), session);
    }

    /** The registry of the store's actions, started. */
    public ApiRegistry registry() {
        return registry;
    }

    // :: Accessors

    public UserRepository userRepo() {
        return userRepo;
    }

    public ProductRepository productRepo() {
        return productRepo;
    }

    public PurchaseRepository purchaseRepo() {
        return purchaseRepo;
    }

    public PurchaseItemRepository purchaseItemRepo() {
        return purchaseItemRepo;
    }

    /** The database the environment runs on. */
    public AgroalDataSource dataSource() {
        return datasource;
    }

    public void resetDatabase() {
        try (var connection = datasource.getConnection()) {
            new DBCreate()
                    .withConnection(connection)
                    .withReset()
                    .run();
        } catch (SQLException caught) {
            throw ExceptionUtils.asRuntimeException(caught);
        }
    }

    // :: Lifecycle outside JUnit 4 (the property tests run on the JUnit Platform, without rules)

    public void start() {
        try {
            before();
        } catch (Throwable caught) {
            cleanUp.run();
            throw ExceptionUtils.asRuntimeException(caught);
        }
    }

    /** What runs the background work while the environment is up: the remote host and the sign-in take it. */
    public ScheduledExecutorForTest scheduler() {
        return this.executor;
    }

    public void stop() {
        after();
    }

    // :: ExternalResource lifecycle

    @Override
    protected void before() throws Throwable {
        executor = new ScheduledExecutorForTestAsync();
        ScheduledExecutor.BEAN.set(executor);
        cleanUp.push(() -> {
            executor.shutdown();
            executor = null;
            ScheduledExecutor.BEAN.set(null);
        });

        var dbName = mode == Mode.LOCAL ? "wedocode-store" : "wedocode-store-rest";
        var ds = AgroalDataSource.from(
                new AgroalDataSourceConfigurationSupplier()
                        .connectionPoolConfiguration(cp -> cp
                                .maxSize(10)
                                .minSize(1)
                                .initialSize(1)
                                .connectionFactoryConfiguration(cf -> cf
                                        .jdbcUrl("jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
                                        .principal(new NamePrincipal("sa"))
                                        .credential(new SimplePassword("sa"))
                                        .connectionProviderClassName("org.h2.jdbcx.JdbcDataSource"))));
        datasource = ds;
        cleanUp.push(() -> {
            ds.close();
            datasource = null;
        });

        var basePath = Paths.get("work");
        StoreConfig.Internals.setWorkDir(basePath);

        // Cryptography infrastructure: the real hosts (backend, Vaadin, SWT, TeaVM) install it in their
        // composition root, and the test environment is a host like the others. Without it, PasswordUtil refuses the
        // operation — and login depends on it to check the password digest.
        CryptoProvider.BEAN.set(new JceCryptoProvider());
        cleanUp.push(() -> CryptoProvider.BEAN.set(null));

        var used = dataSourceWrapper.apply(ds);
        StoreRepositoryBootstrap.initialize(used, cleanUp);
        var limitBefore = StoreConfig.getAuthRequestsPerMinute();
        StoreConfig.Internals.setAuthRequestsPerMinute(authRequestsPerMinute);
        cleanUp.push(() -> StoreConfig.Internals.setAuthRequestsPerMinute(limitBefore));
        StoreRepositoryBootstrap.initializeSecurity(JWT_SECRET, executor, cleanUp);

        userRepo = UserRepository.BEAN.get();
        productRepo = ProductRepository.BEAN.get();
        purchaseRepo = PurchaseRepository.BEAN.get();
        purchaseItemRepo = PurchaseItemRepository.BEAN.get();

        SessionApplication.ActionsOf actionsOf;
        if (mode == Mode.LOCAL) {
            registry = StoreApiImpls.start(cleanUp);
            actionsOf = StoreApiImpls::actions;
        } else {
            // the server's side: the actions published over HTTP, as the backend does
            registry = StoreApiImpls.registry(token -> {
                var service = AuthenticationService.BEAN.get();
                return service == null ? null : service.resolveToken(token);
            });
            var tasks = new ApiTasks(executor);
            cleanUp.push(tasks::close);
            var dispatcher = new ApiDispatcher(registry, tasks);
            javalin = Javalin.create(config -> {
                config.http.maxRequestSize = 10_000_000L;
                ClientAddress.install(config, trustedProxies);
                JavalinApiRoutes.configure(config, "", registry, dispatcher);
            }).start("127.0.0.1", 0);
            cleanUp.push(() -> {
                javalin.stop();
                javalin = null;
            });

            // the client's side: each action called here goes over HTTP, with the client's locale (the server's clock)
            actionsOf = (session, clientAddress, locale, clock) -> new HttpActionRunner(new JdkApiTransport(URI.create(
                    baseUrl() + "/api")), session, locale);
        }
        var before = ACTIONS.getAndSet(actionsOf);
        cleanUp.push(() -> ACTIONS.set(before));
    }

    @Override
    protected void after() {
        cleanUp.run();
    }
}
