package br.com.wdc.framework.cube.remote.javalin;

import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.net.TrustedProxies;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;

/**
 * Whether a socket may open on the dispatcher's route, checked before the upgrade: refused with {@code 403}, the
 * socket never opens and holds nothing.
 * <ul>
 * <li>Its {@code Origin}: none (a client that is no browser: a desktop or mobile app), the address the request was
 * sent to ({@code Host}: a page of this host, at whatever address a proxy in front gives it), or one the host allows
 * ({@link #allowOrigins}). A page of another site never opens one, even holding a session id.</li>
 * <li>With {@link #requireTls}, its transport: HTTPS — its own, or the {@code X-Forwarded-Proto} of a trusted proxy
 * in front — or a client on this machine (loopback), for development. The connection's key is agreed by an
 * unauthenticated ECDH, which only TLS keeps from an active attacker on the way.</li>
 * </ul>
 */
final class UpgradePolicy {

    private static final Log LOG = Log.getLogger(UpgradePolicy.class);

    /** The header a proxy in front tells the scheme the client used in. */
    static final String FORWARDED_PROTO = "X-Forwarded-Proto";

    private final TrustedProxies proxies;
    private volatile Predicate<String> allowedOrigins = origin -> false;
    private volatile boolean tlsRequired;

    UpgradePolicy(TrustedProxies proxies) {
        this.proxies = Objects.requireNonNull(proxies, "proxies");
    }

    /** The origins of other sites whose pages may open a socket, besides the host's own. */
    void allowOrigins(Predicate<String> allowed) {
        this.allowedOrigins = Objects.requireNonNull(allowed, "allowed");
    }

    /** Whether a socket must come over TLS (a client on this machine may always come). */
    void requireTls(boolean required) {
        this.tlsRequired = required;
    }

    /** Refuses the upgrade ({@code 403}) of a socket this host does not take. */
    void check(Context ctx) {
        var origin = ctx.header("Origin");
        if (origin != null && !sameHost(origin, ctx.header("Host")) && !this.allowedOrigins.test(origin)) {
            LOG.warn("WebSocket refused: origin {} is not allowed", origin);
            throw new ForbiddenResponse("origin_not_allowed");
        }
        if (this.tlsRequired && !this.overTls(ctx)) {
            LOG.warn("WebSocket refused: not over TLS, which the host requires");
            throw new ForbiddenResponse("tls_required");
        }
    }

    private boolean overTls(Context ctx) {
        var peer = ctx.req()
                .getRemoteAddr();
        if ("https".equalsIgnoreCase(ctx.scheme())) {
            return true;
        }
        if (this.proxies.contains(peer)) {
            return "https".equalsIgnoreCase(ctx.header(FORWARDED_PROTO))
                    || isLoopback(this.proxies.clientAddress(peer, ctx.header(TrustedProxies.HEADER)));
        }
        return isLoopback(peer);
    }

    /** Whether the address is this machine's (IPv4 {@code 127.0.0.0/8}, IPv6 {@code ::1}). */
    static boolean isLoopback(String address) {
        if (address == null) {
            return false;
        }
        return address.startsWith("127.") || address.equals("::1") || address.equals("0:0:0:0:0:0:0:1")
                || address.equals("[::1]");
    }

    /**
     * Whether {@code origin} ({@code scheme://host[:port]}) names the address the request went to ({@code host},
     * {@code host[:port]}): the same host, and the same port, either one's own or the origin scheme's default.
     */
    static boolean sameHost(String origin, String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(origin.trim());
        } catch (IllegalArgumentException notAnOrigin) {
            return false;
        }
        if (uri.getScheme() == null || uri.getHost() == null) {
            return false;
        }
        var scheme = uri.getScheme()
                .toLowerCase(Locale.ROOT);
        int defaultPort = scheme.equals("https") ? 443 : scheme.equals("http") ? 80 : -1;
        int originPort = uri.getPort() != -1 ? uri.getPort() : defaultPort;
        URI requested;
        try {
            requested = URI.create("//" + host.trim());
        } catch (IllegalArgumentException notAHost) {
            return false;
        }
        if (requested.getHost() == null) {
            return false;
        }
        int hostPort = requested.getPort() != -1 ? requested.getPort() : defaultPort;
        return uri.getHost()
                .equalsIgnoreCase(requested.getHost()) && originPort == hostPort;
    }
}
