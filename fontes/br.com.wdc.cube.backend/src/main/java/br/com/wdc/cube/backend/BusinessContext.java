package br.com.wdc.cube.backend;

import java.util.List;
import java.util.concurrent.ScheduledExecutorService;

import javax.sql.DataSource;

import br.com.wdc.cube.backend.cluster.ClusterKey;
import br.com.wdc.cube.backend.cluster.ClusterMesh;
import br.com.wdc.cube.backend.cluster.StoreCluster;
import br.com.wdc.cube.backend.supports.JtaSupport;
import br.com.wdc.cube.backend.supports.JwtSecretSupport;
import br.com.wdc.cube.backend.supports.SqlDataSourceSupport;
import br.com.wdc.framework.api.server.ApiDispatcher;
import br.com.wdc.framework.api.server.ApiRegistry;
import br.com.wdc.framework.api.server.javalin.JavalinApiRoutes;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.api.security.CryptoProvider;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.persistence.impl.StoreRepositoryBootstrap;
import br.com.wdc.store.persistence.impl.concurrent.ScheduledExecutorAdapter;
import br.com.wdc.store.persistence.impl.security.AuthenticationServiceImpl;
import br.com.wdc.store.persistence.impl.security.SessionEvents;
import br.com.wdc.store.presentation.presenter.open.login.LoginPresenter;
import br.com.wdc.store.scripts.codegen.GenerateOpenApi;
import br.com.wdc.store.scripts.sgbd.DBCreate;
import br.com.wdc.store.view.remote.host.RemoteHostBootstrap;

import io.javalin.config.JavalinConfig;

public class BusinessContext {

    private static final Log LOG = Log.getLogger(BusinessContext.class);

    private DataSource dataSource;

    private volatile ApiRegistry apiRegistry;

    private volatile ApiDispatcher apiDispatcher;

    private volatile StoreCluster cluster;

    /** The addresses of {@code cluster.peers}, connected to once the server is up ({@link #startCluster}). */
    private List<String> peers = List.of();

    /** The module's DataSource, once {@link #configure} ran; {@code null} before. */
    public DataSource dataSource() {
        return dataSource;
    }

    /**
     * Publishes the store's actions at {@code <prefix>/api}, and their OpenAPI document at
     * {@code <prefix>/openapi.json}; after {@link #configure}.
     */
    public void configureApi(JavalinConfig config, String prefix) {
        JavalinApiRoutes.configure(config, prefix, apiRegistry, apiDispatcher);
        var document = GenerateOpenApi.toJson(apiRegistry.contracts(), prefix + "/api");
        config.routes.get(prefix + "/openapi.json", ctx -> ctx.contentType("application/json")
                .result(document));
    }

    public void configure(Defer cleanUp) {
        try {
            // loaded from the work directory by BackendServer.main
            var config = StoreConfig.getConfig();

            // CryptoProvider is required by PasswordUtil (used by the presentation layer on login)
            CryptoProvider.BEAN.set(new JceCryptoProvider());
            cleanUp.push(() -> CryptoProvider.BEAN.set(null));

            // Initialize centralized scheduled tasks manager with Virtual Thread executor
            var scheduledExecutor = createScheduledExecutor();

            // Service now use direct ReentrantReadWriteLock and execute synchronously on Virtual Threads
            ScheduledExecutor.BEAN.set(new ScheduledExecutorAdapter(scheduledExecutor));
            cleanUp.push(() -> {
                scheduledExecutor.close();
                ScheduledExecutor.BEAN.set(null);
            });

            var dbPrefix = "";

            // Transactions: initializes the Narayana TransactionManager if application.toml asks for it
            // (database.transaction = jta). Must come before the DataSource so the pool gets enlisted.
            var jtaSupport = new JtaSupport(dbPrefix, config);
            jtaSupport.init(cleanUp);

            var dsSupport = new SqlDataSourceSupport(dbPrefix, config);
            var dataSource = dsSupport.init(cleanUp);
            this.dataSource = dataSource;
            cleanUp.push(() -> this.dataSource = null);

            // Warns if JTA was requested but the TransactionManager did not start (running as plain JDBC).
            jtaSupport.warnIfModeMismatch();

            // The module's DataSource is injected into the bootstrap (no global holder): it binds this module's
            // DSLContext and TransactionService to this DataSource.
            StoreRepositoryBootstrap.initialize(dataSource, dsSupport.isLogEnabled(), dsSupport.getDialect(), cleanUp);

            // Schema: creates what is missing and seeds a new database; database.reset clears the rows and seeds again.
            // After the bootstrap, because DBReset writes through the repositories.
            try (var connection = dataSource.getConnection()) {
                var command = new DBCreate()
                        .withConnection(connection);
                if (config.getBoolean(dbPrefix + "database.reset", false)) {
                    command.withReset();
                }
                command.run();
            }

            // The store's actions: what the web server publishes at /api and what the presenters here call
            this.apiRegistry = StoreApiImpls.start(cleanUp);
            this.apiDispatcher = new ApiDispatcher(apiRegistry);
            cleanUp.push(() -> {
                this.apiRegistry = null;
                this.apiDispatcher = null;
            });

            // the configured secret, or one generated on the first start and kept in the local configuration — but not
            // for a mesh, whose instances must all have the same one; a weak one is refused: anyone could make tokens
            this.peers = config.getList("cluster.peers");
            var configured = config.get("security.jwt.secret");
            if (!peers.isEmpty() && (configured == null || configured.isBlank())) {
                throw new IllegalStateException("cluster.peers needs security.jwt.secret, the same on every instance: "
                        + "the instances accept each other's tokens and prove to each other a key derived from it");
            }
            var jwtSecret = StoreConfig.requireJwtSecret(JwtSecretSupport.ensure(config));
            StoreConfig.Internals.setJwtSecret(jwtSecret);
            var cluster = createCluster(jwtSecret, cleanUp);
            StoreRepositoryBootstrap.initializeSecurity(jwtSecret,
                    cluster != null ? cluster.sessionEvents() : SessionEvents.NONE, cleanUp);
            followUsersFromRemoteViews(cleanUp);

            LoginPresenter.simulateSlowLogin(config.getBoolean("simulation.slowLogin", false));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to configure store backend context", e);
        }
    }

    /**
     * Makes the remote views follow their user: when a user's sessions are ended — here or on another instance — the
     * remote views signed in as that user are signed out, if the user changed; when notices may have been missed, every
     * remote view checks its user. A remote view holds no session of the API that could be refused instead.
     */
    private static void followUsersFromRemoteViews(Defer cleanUp) {
        if (AuthenticationService.BEAN.get() instanceof AuthenticationServiceImpl auth) {
            var ended = auth.onUserSessionsEnded(RemoteHostBootstrap::signOutUser);
            var missed = auth.onNoticesMissed(RemoteHostBootstrap::signOutChangedUsers);
            cleanUp.push(ended::close);
            cleanUp.push(missed::close);
        }
    }

    /**
     * The mesh to the other instances, when {@code cluster.peers} names them; it tells them, and learns from them, the
     * sessions and the product images that change. Their proof of being one of them is a key derived from the JWT
     * secret, so the mesh needs it.
     */
    private StoreCluster createCluster(String jwtSecret, Defer cleanUp) {
        if (peers.isEmpty()) {
            return null;
        }
        var mesh = new ClusterMesh(ClusterKey.from(jwtSecret));
        cleanUp.push(mesh::close);
        var cluster = new StoreCluster(mesh);
        var images = cluster.shareImageChanges();
        cleanUp.push(images::remove);
        this.cluster = cluster;
        cleanUp.push(() -> this.cluster = null);
        return cluster;
    }

    /** The mesh to the other instances; {@code null} without {@code cluster.peers}. */
    public StoreCluster cluster() {
        return cluster;
    }

    /** Adds the mesh's route, and has it tell the remote view sessions made here (once the remote host is configured). */
    public void configureCluster(JavalinConfig config, Defer cleanUp) {
        if (cluster == null) {
            return;
        }
        cluster.mesh().configure(config);
        var registry = RemoteHostBootstrap.registry();
        if (registry != null) {
            var remoteSessions = cluster.shareRemoteSessions(registry);
            cleanUp.push(remoteSessions::remove);
        }
    }

    public void start(Defer cleanUp) {
        RemoteHostBootstrap.start(cleanUp);
    }

    /** Connects to the other instances: once this one answers, so that each can reach its own address too. */
    public void startCluster() {
        if (cluster != null) {
            cluster.mesh().start(peers);
        }
    }

    /**
     * Creates a Virtual Thread-based executor service for scheduled tasks.
     * 
     * Registered in {@code ScheduledExecutor.BEAN}; it runs the background work, such as the remote sessions' flush
     * and expiry ({@code RemoteApplicationRegistry}). Virtual threads suit that work: short, I/O-bound and infrequent.
     * 
     * @return a new ScheduledExecutorService using Virtual Thread factory
     */
    private ScheduledExecutorService createScheduledExecutor() {
        return java.util.concurrent.Executors
                .newScheduledThreadPool(1, VirtualThreadFactory.ofVirtual("ScheduledTasks"));
    }
}
