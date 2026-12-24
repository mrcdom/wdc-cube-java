package br.com.wdc.store.view.remote.host;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.javalin.RemoteHostModule;
import br.com.wdc.store.domain.StoreConfig;
import io.javalin.config.JavalinConfig;

import java.time.Duration;

/**
 * Bootstrap for the remote.host infrastructure.
 * <p>
 * Registers all Javalin routes and manages the application registry lifecycle.
 * <p>
 * Usage in the backend:
 * <pre>
 * // During server configuration:
 * RemoteHostBootstrap.configure(javalinConfig, trustedProxies);
 *
 * // During business context startup:
 * RemoteHostBootstrap.start();
 *
 * // During shutdown:
 * RemoteHostBootstrap.stop();
 * </pre>
 */
public final class RemoteHostBootstrap {

    private static final Logger LOG = LoggerFactory.getLogger(RemoteHostBootstrap.class);

    private static RemoteHostModule<StoreApplicationImpl> module;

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
        eachApplication(app -> app.signOutUser(userId));
    }

    /** Notices of the other instances may have been missed: every remote view checks the user it has. */
    public static void signOutChangedUsers() {
        eachApplication(StoreApplicationImpl::signOutUserIfChanged);
    }

    /** Runs {@code action} for each live application, off the caller's thread: each waits for its own action in progress. */
    private static void eachApplication(java.util.function.Consumer<StoreApplicationImpl> action) {
        var registry = StoreApplicationImpl.getRegistry();
        if (registry == null) {
            return;
        }
        var scheduler = br.com.wdc.framework.commons.concurrent.ScheduledExecutor.BEAN.get();
        for (var app : registry.applications()) {
            Runnable task = () -> {
                try {
                    action.accept(app);
                } catch (RuntimeException e) {
                    LOG.warn("Checking the user of remote session {}", RemoteAppSecurity.logName(app.getId()), e);
                }
            };
            if (scheduler != null) {
                scheduler.execute(task::run);
            } else {
                task.run();
            }
        }
    }

    /**
     * Starts the application registry (flush loop, expiry checker).
     */
    public static void start(Defer cleanUp) {
        module.start(cleanUp);
    }

    /**
     * Registers all remote.host routes on the given Javalin configuration.
     * Context paths are discovered from the work directory's {@code frontend/}.
     *
     * @param proxies the proxies in front whose {@code X-Real-IP} names a socket's client
     */
    public static void configure(JavalinConfig config, TrustedProxies proxies) {
        var appConfig = StoreConfig.getConfig();

        // The key that signs session ids and addresses: derived from the JWT secret, the same on every instance
        var jwtSecret = StoreConfig.getJwtSecret();
        if (jwtSecret == null || jwtSecret.isBlank()) {
            throw new IllegalStateException("The remote host needs security.jwt.secret: its signing key derives from it");
        }
        var security = RemoteAppSecurity.withKey(RemoteSigningKey.from(jwtSecret));

        int maxSessions = appConfig.getInt("server.maxSessions", -1);

        var registry = new RemoteApplicationRegistry<>(security, StoreApplicationImpl::createApp);

        if (maxSessions > 0) {
            registry.setMaxSessions(maxSessions);
            LOG.info("Session limit configured: maxSessions={}", maxSessions);
        }

        int sessionTtlSeconds = appConfig.getInt("server.sessionTtlSeconds", -1);
        if (sessionTtlSeconds == 0) {
            registry.setSessionLifeSpan(Duration.ZERO);
            LOG.info("Session TTL disabled: sessions released immediately on disconnect");
        } else if (sessionTtlSeconds > 0) {
            registry.setSessionLifeSpan(Duration.ofSeconds(sessionTtlSeconds));
            LOG.info("Session TTL configured: {}s", sessionTtlSeconds);
        }

        StoreApplicationImpl.initialize(registry);

        String[] contextPaths = discoverFrontendContextPaths();
        module = new RemoteHostModule<>(registry, proxies, contextPaths);
        module.configure(config);
    }

    private static String[] discoverFrontendContextPaths() {
        Path frontendBase = StoreConfig.getFrontendDir();
        if (!Files.isDirectory(frontendBase)) {
            LOG.warn("Frontend directory not found: {} — no context paths registered", frontendBase);
            return new String[0];
        }

        try (Stream<Path> subdirs = Files.list(frontendBase)) {
            String[] paths = subdirs
                    .filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith("remote."))
                    .toArray(String[]::new);
            LOG.info("Discovered frontend context paths: {}", (Object) paths);
            return paths;
        } catch (IOException e) {
            LOG.warn("Failed to scan frontend directory: {}", frontendBase, e);
            return new String[0];
        }
    }
}
