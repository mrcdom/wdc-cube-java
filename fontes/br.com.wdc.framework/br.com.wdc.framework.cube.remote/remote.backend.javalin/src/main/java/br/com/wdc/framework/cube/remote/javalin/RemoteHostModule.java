package br.com.wdc.framework.cube.remote.javalin;

import br.com.wdc.framework.commons.net.TrustedProxies;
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
 * // During startup:
 * module.start();
 *
 * // During shutdown:
 * module.stop();
 * </pre>
 */
public final class RemoteHostModule<T extends RemoteApplication> {

    private final RemoteAppSecurity security;
    private final RemoteApplicationRegistry<T> registry;
    private final String[] contextPaths;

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
        this.dispatcherController = new DispatcherController(registry, proxies);
        this.indexHtmlController = new IndexHtmlController();
        this.sessionInitController = new SessionInitController(registry);
        this.downloadController = new DownloadController(registry);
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
     * Starts the application registry (flush loop, expiry checker).
     */
    public void start(Defer cleanUp) {
        registry.init(cleanUp);
    }

    public RemoteAppSecurity getSecurity() {
        return security;
    }

    public RemoteApplicationRegistry<T> getRegistry() {
        return registry;
    }
}
