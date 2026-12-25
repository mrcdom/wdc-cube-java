package br.com.wdc.cube.backend;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;

import br.com.wdc.cube.backend.BackendServer.CorsSettings;
import br.com.wdc.framework.api.ApiTiming;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;

/**
 * The server's CORS: a page of an allowed origin gets the headers that let it read the responses; one of another origin
 * gets none — its browser then keeps the response from it — but the request is served, as the specification has it,
 * rather than refused. (Javalin's CORS plugin answers 400 to an origin it does not list.) A request from a page this
 * server served is not cross-origin and carries no {@code Origin} here ({@link SameOriginFilter}).
 *
 * <p>
 * The allowed origins ({@code server.cors.allowedHosts}): an origin as the browser sends it ({@code scheme://host[:port]},
 * {@code tauri://localhost}); a host without a scheme means {@code https}; {@code *.example.org} (or
 * {@code https://*.example.org}) allows the subdomains of {@code example.org} on https at its default port, not the
 * domain itself; any other wildcard stops the start. With {@code allowAll}, any origin may read the answers ({@code *}),
 * and none with credentials.
 * </p>
 */
public final class Cors {

    private static final String ALLOWED_METHODS = "GET, POST, PUT, PATCH, DELETE, OPTIONS";

    private final CorsSettings settings;

    public Cors(CorsSettings settings) {
        this.settings = settings;
    }

    public void configure(JavalinConfig config) {
        config.routes.before(this::addHeaders);
        // the preflight: answered here, for any path, before routing (which would answer 404 to an OPTIONS)
        config.routes.before(ctx -> {
            if (ctx.method() == HandlerType.OPTIONS && ctx.header("Access-Control-Request-Method") != null) {
                ctx.status(204);
                ctx.skipRemainingHandlers();
            }
        });
    }

    private void addHeaders(Context ctx) {
        if (!settings.allowAll()) {
            // the answer depends on the Origin, which a cache must tell apart: also an answer to a request with none,
            // or with one refused
            addVary(ctx, "Origin");
        }
        var origin = ctx.header("Origin");
        if (origin == null || !(settings.allowAll() || allows(origin, settings.allowedHosts()))) {
            return;
        }
        ctx.header("Access-Control-Allow-Origin", settings.allowAll() ? "*" : origin);
        // an action's answer says what the server took: unless exposed, a page of another origin cannot read it
        ctx.header("Access-Control-Expose-Headers", ApiTiming.SERVER_TIMING_HEADER);
        if (settings.allowCredentials()) {
            ctx.header("Access-Control-Allow-Credentials", "true");
        }
        if (ctx.method() == HandlerType.OPTIONS) {
            ctx.header("Access-Control-Allow-Methods", ALLOWED_METHODS);
            var requested = ctx.header("Access-Control-Request-Headers");
            if (requested != null) {
                ctx.header("Access-Control-Allow-Headers", requested);
            }
            ctx.header("Access-Control-Max-Age", "600");
        }
    }

    /**
     * Adds {@code header} to the answer's {@code Vary}, after what it holds already, once: a {@code Vary} put on an
     * answer goes through here, so none takes another's place.
     */
    public static void addVary(Context ctx, String header) {
        var res = ctx.res();
        var vary = res.getHeader("Vary");
        if (vary == null || vary.isBlank()) {
            res.setHeader("Vary", header);
            return;
        }
        for (var listed : vary.split(",")) {
            if (listed.strip()
                    .equalsIgnoreCase(header) || listed.strip()
                            .equals("*")) {
                return;
            }
        }
        res.setHeader("Vary", vary + ", " + header);
    }

    /**
     * Whether {@code entry}, which holds a {@code *}, is a wildcard this class reads: {@code *.example.org} or
     * {@code https://*.example.org}, and nothing more. A wildcard stands for subdomains on https, at its default port:
     * {@code http://*.x} would let anyone on the network answer as one of them, and a port pins what it leaves open.
     */
    static boolean isValidWildcard(String entry) {
        var listed = wildcardOf(entry);
        if (!listed.startsWith("*.")) {
            return false;
        }
        var domain = listed.substring(2);
        return !domain.isEmpty() && domain.chars()
                .allMatch(c -> Character.isLetterOrDigit(c) || c == '-' || c == '.')
                && !domain.startsWith(".") && !domain.endsWith(".");
    }

    /**
     * Whether {@code entry}, which holds no {@code *}, is an origin as a browser sends it: {@code scheme://host[:port]},
     * or a host (with its port, if any) that means {@code https}; no path, query, fragment or user.
     */
    static boolean isValidOrigin(String entry) {
        var listed = entry.trim();
        if (listed.isEmpty() || listed.chars()
                .anyMatch(Character::isWhitespace)) {
            return false;
        }
        try {
            var uri = new URI(listed.contains("://") ? listed : "https://" + listed);
            return uri.getScheme() != null && uri.getHost() != null && uri.getUserInfo() == null
                    && (uri.getRawPath() == null || uri.getRawPath()
                            .isEmpty())
                    && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (URISyntaxException notAnOrigin) {
            return false;
        }
    }

    /** An entry as compared: trimmed, in lower case, a wildcard without the {@code https://} it may be written with. */
    private static String wildcardOf(String entry) {
        var listed = entry.trim()
                .toLowerCase(Locale.ROOT);
        return listed.startsWith("https://*.") ? listed.substring("https://".length()) : listed;
    }

    /** Whether {@code origin} is one of the {@code allowed} (see the class for their forms). */
    static boolean allows(String origin, List<String> allowed) {
        if (origin == null || "null".equals(origin)) {
            return false;
        }
        var sent = origin.toLowerCase(Locale.ROOT);
        for (var entry : allowed) {
            var listed = wildcardOf(entry);
            if (listed.startsWith("*.")) {
                var domain = listed.substring(1); // ".example.org"
                var host = sent.startsWith("https://") ? sent.substring("https://".length()) : null;
                if (host != null && host.endsWith(domain) && host.length() > domain.length() && host.indexOf(':') < 0) {
                    return true;
                }
            } else if (sent.equals(listed.contains("://") ? listed : "https://" + listed)) {
                return true;
            }
        }
        return false;
    }
}
