package br.com.wdc.cube.backend;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.jetty.ee10.servlet.FilterHolder;

import br.com.wdc.cube.backend.controller.DevDbResetController;
import br.com.wdc.cube.backend.controller.DevGcController;
import br.com.wdc.cube.backend.controller.DevHeapController;
import br.com.wdc.cube.backend.controller.DevReloadController;
import br.com.wdc.cube.backend.controller.ImageController;
import br.com.wdc.cube.backend.controller.LandingPageController;
import br.com.wdc.cube.backend.controller.WebCacheController;
import br.com.wdc.cube.backend.observability.Observability;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.server.javalin.ClientAddress;
import br.com.wdc.framework.api.server.javalin.Cors;
import br.com.wdc.framework.api.server.javalin.CorsSettings;
import br.com.wdc.framework.api.server.javalin.JavalinApiRoutes;
import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.log.Slf4jLogFactory;
import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.domain.config.AppConfig;
import br.com.wdc.store.api.product.ProductImageUpdate;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.view.remote.host.RemoteHostBootstrap;
import io.javalin.Javalin;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;
import io.javalin.http.staticfiles.Location;

/**
 * The Javalin HTTP server of the WDC Store: serves the web frontends from {@code work/deployment}, the remote host's
 * WebSocket sessions, the REST API of the actions ({@code /api}, with its {@code /openapi.json}) and the product images.
 */
@SuppressWarnings({ "java:S2139", "java:S1192" })
public class BackendServer {

    public static void main(String[] args) {
        // a server shows nothing: the product images are scaled (ImageController) without a display
        if (System.getProperty("java.awt.headless") == null) {
            System.setProperty("java.awt.headless", "true");
        }
        try {
            BackendServer.doMain(args);
        } catch (Throwable failed) {
            // a start that fails ends the process: a thread it started would keep it alive, serving nothing
            failed.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static Log LOG = Log.getLogger(BackendServer.class);

    /**
     * The largest request body: the largest image in Base64 (four bytes for every three), with room for the rest of
     * the JSON. A larger one is a 413. The proxy in front takes as much ({@code client_max_body_size} in the compose
     * setup's nginx.conf).
     */
    static final long MAX_REQUEST_SIZE = ProductImageUpdate.MAX_IMAGE * 4L / 3 + 64 * 1024;

    private static final String STATIC_FILES_DIR = "/META-INF/resources";
    private static final String STATIC_IMAGES_FILES_DIR = STATIC_FILES_DIR + "/images";
    private static final String STATIC_HOSTED_IMAGE_PATH = "/images";

    private static final int DEFAULT_PORT = 8080;

    /**
     * CORS allowlist applied when {@code server.cors.allowAll} is {@code false}.
     * Covers the Tauri desktop app (its three origin schemes), Android WebView and local dev hosts.
     */
    private static final List<String> DEFAULT_ALLOWED_HOSTS = List.of(
            "tauri://localhost", "https://tauri.localhost", "http://tauri.localhost",
            "http://localhost:8080", "http://store-wdc.localhost:8080");

    private final Defer cleanUp = new Defer();
    private final int port;
    private final boolean devMode;
    private final CorsSettings corsSettings;
    /** The remote views' host of this server. */
    private final RemoteHostBootstrap remoteHost = new RemoteHostBootstrap();
    private final BusinessContext businessContext = new BusinessContext(remoteHost);
    private final Observability observability;
    /**
     * The proxies in front whose {@code X-Real-IP} names the client ({@code server.trustedProxies}: addresses and CIDR
     * ranges), for the REST and the remote views alike; none by default, and then the connection's address is the
     * client's.
     */
    private final TrustedProxies trustedProxies;
    private Javalin app;

    public BackendServer(int port, boolean devMode) {
        this(port, devMode, new CorsSettings(false, DEFAULT_ALLOWED_HOSTS, true));
    }

    public BackendServer(int port, boolean devMode, CorsSettings corsSettings) {
        this.port = port;
        this.devMode = devMode;
        this.corsSettings = corsSettings;
        var config = StoreConfig.getConfig();
        this.trustedProxies = new TrustedProxies(config == null ? List.of() : config.getList("server.trustedProxies"));
        this.observability = new Observability(config == null ? null : config.get("management.token"),
                businessContext::dataSource, remoteHost::registry,
                businessContext::cluster);
    }

    public BackendServer() {
        this(DEFAULT_PORT, false);
    }

    /**
     * Creates and configures the Javalin application instance.
     */
    private Javalin createJavalinApp() {
        return Javalin.create(config -> {
            // Javalin 7+ built-in virtual thread support for request handling.
            config.concurrency.useVirtualThreads = true;
            // what ctx.ip() answers, and so what the sign-in's limit counts: the client, also behind a proxy
            ClientAddress.install(config, trustedProxies);

            // Configure WebSocket idle timeout at the WebSocket container level.
            // Two minutes keeps a reasonable fail-fast window while leaving ample margin
            // over the 15-second keepalive used by browser and server.
            config.jetty.modifyWebSocketServletFactory(wsFactory -> wsFactory.setIdleTimeout(Duration.ofMinutes(2)));

            // Register MIME types and strip charset for binary/module resources.
            // BinaryContentTypeFilter ensures .wasm → application/wasm and .mjs → application/javascript
            // without the charset suffix that Jetty appends and browsers reject.
            config.jetty.modifyServletContextHandler(handler -> {
                handler.getMimeTypes().addMimeMapping("wasm", "application/wasm");
                handler.getMimeTypes().addMimeMapping("mjs", "application/javascript");
                handler.getMimeTypes().addMimeMapping("webmanifest", "application/manifest+json");
                var filterHolder = new FilterHolder(new BinaryContentTypeFilter());
                handler.addFilter(filterHolder, "/*", java.util.EnumSet.of(jakarta.servlet.DispatcherType.REQUEST));
            });

            // CORS, from config (server.cors.*): an allowed origin gets the headers, another is served without them
            if (corsSettings.allowAll()) {
                LOG.info("CORS: any origin, without credentials (server.cors.allowAll=true)");
            } else {
                LOG.info("CORS: allowed origins {}", corsSettings.allowedHosts());
            }
            new Cors(corsSettings).configure(config);

            // Serve frontend assets from work/deployment/<subdir> (each subdir at its own context)
            var contextPrefixes = configureFrontendStaticFiles(config);

            config.staticFiles.add(staticFileConfig -> {
                staticFileConfig.directory = STATIC_IMAGES_FILES_DIR;
                staticFileConfig.location = Location.CLASSPATH;
                staticFileConfig.hostedPath = STATIC_HOSTED_IMAGE_PATH;
                staticFileConfig.precompressMaxSize = 0;
            });

            // Configure default content type
            config.http.defaultContentType = "application/json";
            config.http.maxRequestSize = MAX_REQUEST_SIZE;

            configureRoutes(config, contextPrefixes);
        });
    }

    /**
     * Configures all HTTP routes and WebSocket endpoints.
     *
     * @param contextPrefixes the deployed contexts ({@code /<dirname>}), each with the API under it
     */
    private void configureRoutes(JavalinConfig config, List<String> contextPrefixes) {
        config.routes.exception(Exception.class, (e, ctx) -> {
            LOG.error("Unhandled exception in request processing", e);
            JavalinApiRoutes.answerFailure(ctx, new ApiException(Api.Error.INTERNAL));
        });

        config.routes.before(ctx -> {
            // a path under /dispatcher/ carries a session's route, and a download's signed address: neither goes to the
            // log
            if (LOG.isDebugEnabled() && !ctx.path().contains("/dispatcher/")) {
                LOG.debug("HTTP {} {}", ctx.method(), ctx.path());
            }
        });

        // Request timing, /metrics (with management.token) and the health checks
        observability.configure(config);
        ImageController.configure(config);
        WebCacheController.configure(config, StoreConfig.getConfig() == null ? List.of()
                : StoreConfig.getConfig()
                        .getList("server.webCache.hosts"));

        // Remote host: WebSocket dispatcher + session ids. Before the API, the root's and each context's: its session id
        // routes are under /api and /<context>/api, and the web server takes the first route that matches, where the API
        // answers every path no action has
        // a page of another site opens a socket only from an origin CORS allows
        remoteHost.configure(config, trustedProxies,
                origin -> corsSettings.allowAll() || Cors.allows(origin, corsSettings.allowedHosts()));

        // The store's actions over REST (teavm.web, any other client), and under each context, so its pages reach the
        // API without cross-origin issues
        businessContext.configureApi(config, "");
        for (var contextPrefix : contextPrefixes) {
            businessContext.configureApi(config, contextPrefix);
        }

        // Landing page: lists available frontend contexts
        LandingPageController.configure(config);

        // The mesh between instances (cluster.peers): its route, and the remote view sessions it tells
        businessContext.configureCluster(config, cleanUp);

        // Dev-mode live reload: WebSocket + notify endpoint
        if (devMode) {
            DevReloadController.configure(config, cleanUp);
            DevDbResetController.configure(config);
            DevHeapController.configure(config);
            DevGcController.configure(config);
        }

        var deployment = StoreConfig.getDeploymentDir();

        // Ahead of the fallback, which leaves some paths alone, and of the static files
        config.routes.before(ctx -> refuseHiddenFile(ctx, contextPrefixes));

        // SPA fallback: redirect unmatched paths within a frontend context to its index.html.
        // This must be last, after all specific routes are defined.
        config.routes.before(ctx -> {
            // @formatter:off
            String path = ctx.path();
            // Exclude API, WebSocket, health, and static resources from SPA redirect
            if (!path.startsWith("/api/") 
                && !path.contains("/api/")
                && !path.startsWith("/ws/") 
                && !path.startsWith("/health")
                && !path.startsWith("/dispatcher")
                // a session's route under a context: its downloads (/<context>/dispatcher/<route>/download/<n>)
                && !path.contains("/dispatcher/")
                && !path.startsWith("/web-cache/")
                && !path.startsWith("/__dev/")
                && !path.equals("/")) {
                if (isStaticResource(path)) {
                    return;
                }
                // it runs before the static files: what they hold is theirs to serve, whatever its extension
                if (isDeployedFile(deployment, segmentsOf(path))) {
                    // they leave the response's type, the API's JSON by default, on a file whose type they don't know
                    var type = ctx.req().getServletContext().getMimeType(path);
                    ctx.contentType(type != null ? type : "application/octet-stream");
                    return;
                }
                // Resolve context-aware SPA fallback: /<context>/anything -> /<context>/index.html
                int secondSlash = path.indexOf('/', 1);
                if (secondSlash > 0) {
                    String contextPath = path.substring(0, secondSlash);
                    LOG.debug("SPA fallback for path: {} -> {}/index.html", path, contextPath);
                    ctx.redirect(contextPath + "/index.html");
                }
            }
            // @formatter:on
        });
    }

    /**
     * Sends a path inside a deployed context with a name that starts with a dot ({@code .env},
     * {@code .git/settings.json}) to the context's page, whatever its extension and the folders above it: a hidden file
     * is in the context's folder by accident, and is not served.
     */
    private static void refuseHiddenFile(Context ctx, List<String> contextPrefixes) {
        var segments = segmentsOf(ctx.path());
        if (segments.isEmpty() || segments.stream()
                .skip(1)
                .noneMatch(segment -> segment.startsWith("."))) {
            return;
        }
        var contextPrefix = "/" + segments.get(0);
        if (contextPrefixes.contains(contextPrefix)) {
            ctx.redirect(contextPrefix + "/index.html");
            ctx.skipRemainingHandlers();
        }
    }

    /**
     * The names in {@code path}, as the request wrote it ({@code /<context>/…}, still encoded), each decoded on its own;
     * none when it cannot be decoded. The servlet's {@code getPathInfo()} throws for an encoded slash or percent sign.
     */
    private static List<String> segmentsOf(String path) {
        try {
            // a '+' is itself in a path
            return Stream.of(path.substring(1).split("/", -1))
                    .map(segment -> URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8))
                    .toList();
        } catch (IllegalArgumentException notEncoded) {
            return List.of();
        }
    }

    /**
     * Whether the path of these names is a file some context of {@code deployment} holds, whatever its extension. One
     * with an encoded slash, an empty name or a dot one ({@code ..}) is an address of the client's, not a file's. A hidden
     * file does not get here ({@link #refuseHiddenFile}).
     */
    private static boolean isDeployedFile(Path deployment, List<String> segments) {
        var file = deployment;
        try {
            for (var segment : segments) {
                if (segment.isEmpty() || segment.startsWith(".") || segment.contains("/") || segment.contains("\\")) {
                    return false;
                }
                file = file.resolve(segment);
            }
        } catch (InvalidPathException noFile) {
            return false;
        }
        return Files.isRegularFile(file);
    }

    /** The extensions for which a missing file is answered 404, not with the page: those a page's bundle has. */
    private static boolean isStaticResource(String path) {
        // @formatter:off
        return path.endsWith(".js") || 
               path.endsWith(".mjs") || 
               path.endsWith(".wasm") || 
               path.endsWith(".css") || 
               path.endsWith(".html") || 
               path.endsWith(".json") || 
               path.endsWith(".map") ||
               path.endsWith(".png") || 
               path.endsWith(".jpg") || 
               path.endsWith(".gif") ||
               path.endsWith(".svg") ||
               path.endsWith(".woff") || 
               path.endsWith(".woff2") ||
               path.endsWith(".ttf") ||
               path.endsWith(".otf") ||
               path.equals("/");
        // @formatter:on
    }

    /**
     * Scans subdirectories under the work directory's {@code deployment/} and registers each one as an external static file source
     * served at its own context path ({@code /<dirname>/}).
     *
     * @return the prefix of each context served ({@code /<dirname>}), for the API under it ({@link #configureRoutes})
     */
    private List<String> configureFrontendStaticFiles(JavalinConfig config) {
        var contextPrefixes = new ArrayList<String>();
        Path frontendBase = StoreConfig.getDeploymentDir();
        if (!Files.isDirectory(frontendBase)) {
            LOG.info("Deployment directory not found: {} — skipping external static files", frontendBase);
            return contextPrefixes;
        }

        try (Stream<Path> subdirs = Files.list(frontendBase)) {
            subdirs.filter(Files::isDirectory).forEach(subdir -> {
                String dirPath = subdir.toString();
                String contextName = subdir.getFileName().toString();
                String contextPrefix = "/" + contextName;
                config.staticFiles.add(staticFileConfig -> {
                    staticFileConfig.directory = dirPath;
                    staticFileConfig.location = Location.EXTERNAL;
                    staticFileConfig.hostedPath = contextPrefix;
                    staticFileConfig.precompressMaxSize = 0;
                });
                contextPrefixes.add(contextPrefix);
                LOG.info("Serving frontend context '{}' from: {} (with API at {}/api/)", contextName, dirPath,
                        contextPrefix);
            });
        } catch (IOException e) {
            LOG.warn("Failed to scan frontend directory: {}", frontendBase, e);
        }
        return contextPrefixes;
    }

    /**
     * Starts the HTTP server.
     */
    public void start() {
        try {
            this.observability.attach(cleanUp);
            this.businessContext.configure(cleanUp);
            this.app = createJavalinApp();
            cleanUp.push(this.app::stop);
            this.observability.start(cleanUp);

            this.businessContext.start(cleanUp);

            app.start(port);
            LOG.info("Javalin server started on port {}", port);
            this.businessContext.startCluster();
        } catch (Exception e) {
            LOG.error("Failed to start Javalin server", e);
            throw new AssertionError("Server startup failed", e);
        }
    }

    /**
     * Stops the HTTP server and cleans up resources gracefully.
     */
    public void stop() {
        try {
            cleanUp.run();
            LOG.info("Javalin server stopped");
        } catch (Exception e) {
            LOG.error("Error stopping server", e);
        }
    }

    /**
     * Entry point: {@code [--workdir=<folder>] [port]}. The work directory comes from the argument or
     * {@code STORE_WORKDIR} ({@link StoreConfig}); the port from {@code SERVER_PORT}, the argument or
     * {@code server.port}, in that order.
     */
    public static void doMain(String[] args) {
        Path workDir;
        try {
            workDir = StoreConfig.resolveWorkDir(args, System.getenv());
        } catch (IllegalStateException e) {
            System.err.println(e.getMessage());
            System.exit(2);
            return;
        }
        var logging = LogBootstrap.initialize(workDir);
        Log.setFactory(new Slf4jLogFactory());
        LOG = Log.getLogger(BackendServer.class);
        LOG.info("Logging configured from {}", logging != null ? logging
                : "the built-in configuration, to the console: there is no " + LogBootstrap.CONFIG_FILE);

        var config = StoreConfig.Internals.load(workDir);
        LOG.info("Work directory: {}", workDir);
        int port = config.getInt("server.port", DEFAULT_PORT);

        // Parse port from command line arguments if provided (overrides config)
        var rest = StoreConfig.withoutWorkDir(args);
        if (rest.length > 0) {
            try {
                port = Integer.parseInt(rest[0]);
            } catch (NumberFormatException ignored) {
                LOG.warn("Invalid port number: {}, using {}", rest[0], port);
            }
        }

        // Check for port environment variable (overrides config and args)
        String portEnv = System.getenv("SERVER_PORT");
        if (portEnv != null && !portEnv.isBlank()) {
            try {
                port = Integer.parseInt(portEnv);
            } catch (NumberFormatException ignored) {
                LOG.warn("Invalid SERVER_PORT environment variable: {}, using {}", portEnv, port);
            }
        }

        LOG.info("Starting the WDC Store server on port {}", port);

        boolean devMode = config.getBoolean("server.devMode", false);
        CorsSettings corsSettings = resolveCorsSettings(config);
        BackendServer server = new BackendServer(port, devMode, corsSettings);

        // Graceful shutdown on JVM termination
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.info("Shutdown signal received");
            server.stop();
        }));

        server.start();
        // Keep JVM running
        try {
            Thread.currentThread().join();
        } catch (@SuppressWarnings("java:S2142") InterruptedException ignored) {
            LOG.info("Main thread interrupted");
            server.stop();
        }
    }

    /**
     * Resolves the CORS policy from configuration (section {@code [server]}):
     * <ul>
     * <li>{@code cors.allowAll} — when {@code true}, any origin may read the answers, without credentials
     * (development). Default {@code false}.</li>
     * <li>{@code cors.allowedHosts} — comma-separated allowlist used when {@code allowAll} is {@code false}.
     * When absent/blank, falls back to {@link #DEFAULT_ALLOWED_HOSTS}.</li>
     * <li>{@code cors.allowCredentials} — whether to allow cookies/auth headers cross-origin. Default {@code true},
     * and {@code false} with {@code allowAll}, which refuses it.</li>
     * </ul>
     *
     * @throws IllegalArgumentException for a policy {@link CorsSettings} refuses, naming {@code server.cors}
     */
    static CorsSettings resolveCorsSettings(AppConfig config) {
        boolean allowAll = config.getBoolean("server.cors.allowAll", false);
        boolean allowCredentials = config.getBoolean("server.cors.allowCredentials", !allowAll);
        // a TOML list or a comma-separated text, each entry trimmed of its quotes
        List<String> listed = config.getList("server.cors.allowedHosts");
        List<String> allowedHosts = listed.isEmpty() ? DEFAULT_ALLOWED_HOSTS : listed;
        try {
            return new CorsSettings(allowAll, allowedHosts, allowCredentials);
        } catch (IllegalArgumentException refused) {
            throw new IllegalArgumentException("server.cors: " + refused.getMessage(), refused);
        }
    }
}
