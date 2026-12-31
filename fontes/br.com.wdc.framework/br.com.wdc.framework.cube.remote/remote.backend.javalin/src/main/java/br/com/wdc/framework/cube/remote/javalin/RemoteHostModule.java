package br.com.wdc.framework.cube.remote.javalin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Predicate;
import java.util.stream.Stream;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplication;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import io.javalin.config.JavalinConfig;

/**
 * Bootstrap module for a single remote application.
 * <p>
 * Each application creates its own module with its own security, registry,
 * and context paths. The backend calls {@code configure/start/stop} on each module.
 * <p>
 * Example:
 * <pre>
 * var security = RemoteAppSecurity.withKey(signingKey);
 * var registry = new RemoteApplicationRegistry&lt;&gt;(security, myFactory);
 * var module = new RemoteHostModule(registry, "store", "admin");
 *
 * // During Javalin configuration:
 * module.configure(javalinConfig);
 *
 * // During startup: the registry's flush and expiry run on the server's scheduler, until cleanUp runs
 * module.start(scheduler, cleanUp);
 * </pre>
 */
public final class RemoteHostModule<T extends RemoteApplication> {

    private static final Log LOG = Log.getLogger(RemoteHostModule.class);

    private final RemoteAppSecurity security;
    private final RemoteApplicationRegistry<T> registry;
    private final String[] contextPaths;

    private final UpgradePolicy upgradePolicy;
    private final DispatcherController dispatcherController;
    private final IndexHtmlController indexHtmlController;
    private final SessionInitController sessionInitController;
    private final DownloadController downloadController;

    /** Believes no {@code X-Real-IP}: each socket's address is its client's. */
    public RemoteHostModule(RemoteApplicationRegistry<T> registry, String... contextPaths) {
        this(registry, TrustedProxies.NONE, contextPaths);
    }

    /**
     * @param proxies the proxies in front whose {@code X-Real-IP} names a socket's client; from any other socket, the
     *                header is not believed
     */
    public RemoteHostModule(RemoteApplicationRegistry<T> registry, TrustedProxies proxies, String... contextPaths) {
        this.security = registry.getSecurity();
        this.registry = registry;
        this.contextPaths = contextPaths;
        this.upgradePolicy = new UpgradePolicy(proxies);
        this.dispatcherController = new DispatcherController(registry, proxies, this.upgradePolicy);
        this.indexHtmlController = new IndexHtmlController();
        this.sessionInitController = new SessionInitController(registry, proxies);
        this.downloadController = new DownloadController(registry);
    }

    /**
     * The origins of other sites whose pages may open a socket here (an app's own origin: {@code tauri://localhost}, a
     * WebView's): a page of this host, and a client that is no browser (it sends no {@code Origin}), always may; any
     * other is refused before the upgrade. None by default.
     */
    public RemoteHostModule<T> withAllowedOrigins(Predicate<String> allowed) {
        this.upgradePolicy.allowOrigins(allowed);
        return this;
    }

    /**
     * Whether a socket must come over TLS — its own, or a trusted proxy's in front ({@code X-Forwarded-Proto}); a client
     * on this machine may always come, for development. The connection's key is agreed by an unauthenticated ECDH: only
     * TLS keeps an active attacker on the way from reading and changing it, so a host in production requires it. Off by
     * default.
     */
    public RemoteHostModule<T> withTlsRequired(boolean required) {
        this.upgradePolicy.requireTls(required);
        return this;
    }

    /**
     * Registers all routes (WebSocket dispatcher, index.html headers, session init, downloads) for this module.
     */
    public void configure(JavalinConfig config) {
        dispatcherController.configure(config, contextPaths);
        indexHtmlController.configure(config, contextPaths);
        sessionInitController.configure(config, contextPaths);
        downloadController.configure(config, contextPaths);
    }

    /**
     * Starts the application registry's background work on {@code scheduler}: the flush loop and the expiry checker.
     * {@code cleanUp} stops them.
     */
    public void start(ScheduledExecutor scheduler, Defer cleanUp) {
        registry.init(scheduler, cleanUp);
    }

    public RemoteAppSecurity getSecurity() {
        return security;
    }

    public RemoteApplicationRegistry<T> getRegistry() {
        return registry;
    }

    /**
     * The context paths of the frontends built under {@code deploymentDir}: the names of its folders that start with
     * {@code prefix} ({@code "remote."} for the remote shells), in no given order. None when the folder is missing or
     * cannot be read, which is logged.
     */
    public static String[] contextPathsUnder(Path deploymentDir, String prefix) {
        if (!Files.isDirectory(deploymentDir)) {
            LOG.warn("Deployment directory not found: {} — no context paths registered", deploymentDir);
            return new String[0];
        }
        try (Stream<Path> folders = Files.list(deploymentDir)) {
            String[] paths = folders.filter(Files::isDirectory)
                    .map(folder -> folder.getFileName()
                            .toString())
                    .filter(name -> name.startsWith(prefix))
                    .toArray(String[]::new);
            LOG.info("Discovered frontend context paths: {}", (Object) paths);
            return paths;
        } catch (IOException e) {
            LOG.warn("Failed to scan deployment directory: {}", deploymentDir, e);
            return new String[0];
        }
    }
}
