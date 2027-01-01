package br.com.wdc.framework.api.server.javalin;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import br.com.wdc.framework.api.ApiTiming;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;

/**
 * A server's CORS: a page of an allowed origin gets the headers that let it read the answers; one of another origin
 * gets none — its browser then keeps the answer from it — but the request is served, as the specification has it,
 * rather than refused (Javalin's own plugin answers 400 to an origin it does not list).
 *
 * <p>
 * A request whose {@code Origin} is the server's own — the host and port it was sent to, its {@code Host} header, as a
 * proxy in front passes it — is not cross-origin: a page served from here loads its scripts and calls its API at
 * whatever address the server is reached, without that address among the allowed ones.
 * </p>
 *
 * <p>
 * The allowed origins ({@link CorsSettings#allowedHosts()}) are compared by their parts, the scheme's default port
 * filled in ({@code https://x:443} is {@code https://x}): an origin as the browser sends it ({@code scheme://host[:port]},
 * {@code tauri://localhost}); a host without a scheme means {@code https}; {@code *.example.org} (or
 * {@code https://*.example.org}) allows the subdomains of {@code example.org} on https at its default port, not the
 * domain itself. The preflight ({@code OPTIONS} with {@code Access-Control-Request-Method}) is answered here, 204, for
 * any path, before routing.
 * </p>
 */
public final class Cors {

    private static final String ALLOWED_METHODS = "GET, POST, PUT, PATCH, DELETE, OPTIONS";

    private final CorsSettings settings;

    public Cors(CorsSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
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
        if (origin == null || isSameOrigin(origin, ctx.header("Host"))
                || !(settings.allowAll() || allows(origin, settings.allowedHosts()))) {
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
     * Whether {@code origin}, a request's {@code Origin}, is one of {@code allowed} (see the class for their forms): for
     * what else a page of another site may reach, such as a remote view's socket. An entry that is no origin allows
     * nothing.
     */
    public static boolean allows(String origin, List<String> allowed) {
        var sent = Origin.parse(origin, false);
        if (sent == null) {
            return false;
        }
        for (var entry : allowed) {
            var listed = Origin.parse(withScheme(entry), true);
            if (listed != null && listed.matches(sent)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code origin} ({@code scheme://host[:port]}) names the address the request was sent to ({@code host},
     * its {@code Host} header, {@code host[:port]}): the same host, and the same port, either one's own or the origin
     * scheme's default.
     */
    static boolean isSameOrigin(String origin, String host) {
        var sent = Origin.parse(origin, false);
        if (sent == null || sent.port() < 0 || host == null || host.isBlank()) {
            return false;
        }
        URI requested;
        try {
            requested = new URI("//" + host.trim());
        } catch (URISyntaxException notAHost) {
            return false;
        }
        if (requested.getHost() == null) {
            return false;
        }
        int port = requested.getPort() >= 0 ? requested.getPort() : defaultPortOf(sent.scheme());
        return sent.host()
                .equalsIgnoreCase(requested.getHost()) && sent.port() == port;
    }

    /** Why {@code entry} cannot be an allowed origin, or {@code null} when it can. */
    static String refusalOf(String entry) {
        if (entry != null && Origin.parse(withScheme(entry), true) != null) {
            return null;
        }
        if (entry != null && entry.contains("*")) {
            return "Not a valid origin: '" + entry + "' (a wildcard is only for https, with no port written)";
        }
        return "Not a valid origin: '" + entry + "' (scheme://host[:port], or a host for https)";
    }

    private static String withScheme(String entry) {
        var listed = entry.trim();
        return listed.contains("://") ? listed : "https://" + listed;
    }

    private static int defaultPortOf(String scheme) {
        return switch (scheme) {
        case "https" -> 443;
        case "http" -> 80;
        default -> -1;
        };
    }

    /**
     * An origin by its parts: the scheme and the host in lower case, and the port, the scheme's default when none is
     * written ({@code -1} for a scheme with none, an application's own such as {@code tauri}); the host starts with
     * {@code *.} in an allowed origin that stands for subdomains.
     */
    private record Origin(String scheme, String host, int port) {

        static Origin parse(String text, boolean asEntry) {
            if (text == null || text.isBlank() || "null".equals(text) || text.chars()
                    .anyMatch(Character::isWhitespace)) {
                return null;
            }
            var wildcard = asEntry && text.contains("://*.");
            if (text.contains("*") && !wildcard) {
                return null;
            }
            URI uri;
            try {
                // "*." is no valid host for URI: a stand-in, put back after
                uri = new URI(wildcard ? text.replace("://*.", "://wildcard.") : text);
            } catch (URISyntaxException notAnOrigin) {
                return null;
            }
            if (uri.getScheme() == null || uri.getHost() == null || uri.getRawUserInfo() != null
                    || (uri.getRawPath() != null && !uri.getRawPath()
                            .isEmpty())
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return null;
            }
            var scheme = uri.getScheme()
                    .toLowerCase(Locale.ROOT);
            var host = uri.getHost()
                    .toLowerCase(Locale.ROOT);
            if (wildcard) {
                // a wildcard stands for subdomains on https, at its default port: http://*.x would let anyone on the
                // network answer as one of them, and a port pins what the wildcard leaves open
                if (!scheme.equals("https") || uri.getPort() >= 0) {
                    return null;
                }
                var domain = host.substring("wildcard.".length());
                if (domain.isEmpty() || domain.startsWith(".") || domain.endsWith(".")) {
                    return null;
                }
                host = "*." + domain;
            }
            return new Origin(scheme, host, uri.getPort() >= 0 ? uri.getPort() : defaultPortOf(scheme));
        }

        boolean matches(Origin sent) {
            if (!scheme.equals(sent.scheme()) || port != sent.port()) {
                return false;
            }
            if (!host.startsWith("*.")) {
                return host.equals(sent.host());
            }
            var domain = host.substring(1); // ".example.org"
            return sent.host()
                    .endsWith(domain) && sent.host()
                            .length() > domain.length();
        }
    }
}
