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
 * Bootstrap for the remote.host infrastructure.
 * <p>
 * Registers all Javalin routes and manages the application registry lifecycle.
 * <p>
 * Usage in the backend:
 * <pre>
 * // During server configuration:
 * RemoteHostBootstrap.configure(javalinConfig, trustedProxies, allowedOrigins);
 *
 * // During business context startup, until cleanUp runs:
 * RemoteHostBootstrap.start(scheduler, cleanUp);
 * </pre>
 */
public final class RemoteHostBootstrap {

    private static RemoteHostModule<StoreApplicationImpl> module;
    private static RemoteHosting<StoreApplicationImpl> hosting;

    private RemoteHostBootstrap() {
    }

    /** The remote view sessions, once {@link #configure} ran; {@code null} before. */
    public static RemoteApplicationRegistry<?> registry() {
        return module == null ? null : module.getRegistry();
    }

    /**
     * The sessions of {@code userId} were ended — here or on another instance: every remote view signed in as that
     * user is signed out, if the user changed since it signed in. Every application is asked, not only those that show
     * the user now: one in the middle of its sign-in answers after it, as whoever it then is.
     */
    public static void signOutUser(long userId) {
        var current = hosting;
        if (current != null) {
            current.forEachApplication(app -> app.signOutUser(userId));
        }
    }

    /** Notices of the other instances may have been missed: every remote view checks the user it has. */
    public static void signOutChangedUsers() {
        var current = hosting;
        if (current != null) {
            current.forEachApplication(StoreApplicationImpl::signOutUserIfChanged);
        }
    }

    /**
     * Starts the application registry's background work on {@code scheduler}: the flush loop and the expiry checker.
     */
    public static void start(ScheduledExecutor scheduler, Defer cleanUp) {
        module.start(scheduler, cleanUp);
    }

    /**
     * Registers all remote.host routes on the given Javalin configuration.
     * Context paths are discovered from the work directory's {@code frontend/}.
     *
     * The limits come from {@code [server]}: {@code maxSessions} and {@code sessionTtlSeconds}; per client address,
     * {@code sessionsPerAddress} (default 50) sessions alive and {@code sessionInitsPerMinute} (default 60) session ids
     * a minute; and {@code requireTls} (default {@code false}), which a host in production turns on.
     *
     * @param proxies        the proxies in front whose {@code X-Real-IP} names a socket's client
     * @param allowedOrigins the origins of other sites whose pages may open a socket (a page of this host always may)
     */
    public static void configure(JavalinConfig config, TrustedProxies proxies, Predicate<String> allowedOrigins) {
        var appConfig = StoreConfig.getConfig();
        // The key that signs session ids and addresses: derived from the JWT secret, the same on every instance
        var security = RemoteAppSecurity.withKey(RemoteSigningKey.from(StoreConfig.getJwtSecret()));
        hosting = StoreApplicationImpl.newHosting(security)
                .withLimits(appConfig.getInt("server.maxSessions", -1), appConfig.getInt("server.sessionTtlSeconds", -1))
                .withAddressLimits(appConfig.getInt("server.sessionsPerAddress", 50),
                        appConfig.getInt("server.sessionInitsPerMinute", 60));
        var contextPaths = RemoteHostModule.contextPathsUnder(StoreConfig.getFrontendDir(), "remote.");
        module = new RemoteHostModule<>(hosting.registry(), proxies, contextPaths)
                .withAllowedOrigins(allowedOrigins)
                .withTlsRequired(appConfig.getBoolean("server.requireTls", false));
        module.configure(config);
    }
}
