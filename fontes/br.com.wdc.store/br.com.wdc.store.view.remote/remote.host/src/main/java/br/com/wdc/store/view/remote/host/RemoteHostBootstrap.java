package br.com.wdc.store.view.remote.host;

import java.util.function.Predicate;

import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteHosting;
import br.com.wdc.framework.cube.remote.javalin.RemoteHostModule;
import br.com.wdc.store.domain.StoreConfig;
import io.javalin.config.JavalinConfig;

/**
 * The remote views' host of one server: its hosting of the sessions and its Javalin routes. The server makes one and
 * keeps it, so nothing of it is static and two servers in one process stay apart.
 * <p>
 * Usage in the backend:
 * <pre>
 * var remoteHost = new RemoteHostBootstrap();
 *
 * // During server configuration:
 * remoteHost.configure(javalinConfig, trustedProxies, allowedOrigins);
 *
 * // During business context startup, until cleanUp runs:
 * remoteHost.start(scheduler, cleanUp);
 * </pre>
 */
public final class RemoteHostBootstrap {

    private volatile RemoteHostModule<StoreApplicationImpl> module;
    private volatile RemoteHosting<StoreApplicationImpl> hosting;

    /** The remote view sessions, once {@link #configure} ran; {@code null} before. */
    public RemoteApplicationRegistry<?> registry() {
        var current = this.module;
        return current == null ? null : current.getRegistry();
    }

    /**
     * The sessions of {@code userId} were ended — here or on another instance: every remote view signed in as that
     * user is signed out, if the user changed since it signed in. Every application is asked, not only those that show
     * the user now: one in the middle of its sign-in answers after it, as whoever it then is.
     */
    public void signOutUser(long userId) {
        var current = this.hosting;
        if (current != null) {
            current.forEachApplication(app -> app.signOutUser(userId));
        }
    }

    /** Notices of the other instances may have been missed: every remote view checks the user it has. */
    public void signOutChangedUsers() {
        var current = this.hosting;
        if (current != null) {
            current.forEachApplication(StoreApplicationImpl::signOutUserIfChanged);
        }
    }

    /**
     * Starts the application registry's background work on {@code scheduler}: the flush loop and the expiry checker.
     */
    public void start(ScheduledExecutor scheduler, Defer cleanUp) {
        this.module.start(scheduler, cleanUp);
    }

    /**
     * Registers all remote.host routes on the given Javalin configuration.
     * Context paths are discovered from the work directory's {@code deployment/}.
     *
     * The limits come from {@code [server]}: {@code maxSessions} and {@code sessionTtlSeconds}; per client address,
     * {@code sessionsPerAddress} (default 50) sessions alive and {@code sessionInitsPerMinute} (default 60) session ids
     * a minute; and {@code requireTls} (default {@code false}), which a host in production turns on.
     *
     * @param proxies        the proxies in front whose {@code X-Real-IP} names a socket's client
     * @param allowedOrigins the origins of other sites whose pages may open a socket (a page of this host always may)
     */
    public void configure(JavalinConfig config, TrustedProxies proxies, Predicate<String> allowedOrigins) {
        var appConfig = StoreConfig.getConfig();
        // The key that signs session ids and addresses: derived from the JWT secret, the same on every instance
        var security = RemoteAppSecurity.withKey(RemoteSigningKey.from(StoreConfig.getJwtSecret()));
        var made = StoreApplicationImpl.newHosting(security)
                .withLimits(appConfig.getInt("server.maxSessions", -1), appConfig.getInt("server.sessionTtlSeconds", -1))
                .withAddressLimits(appConfig.getInt("server.sessionsPerAddress", 50),
                        appConfig.getInt("server.sessionInitsPerMinute", 60));
        var contextPaths = RemoteHostModule.contextPathsUnder(StoreConfig.getDeploymentDir(), "remote.");
        var routes = new RemoteHostModule<>(made.registry(), proxies, contextPaths)
                .withAllowedOrigins(allowedOrigins)
                .withTlsRequired(appConfig.getBoolean("server.requireTls", false));
        routes.configure(config);
        this.hosting = made;
        this.module = routes;
    }
}
