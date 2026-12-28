package br.com.wdc.framework.cube.remote.javalin;

import java.util.Objects;
import java.util.function.BooleanSupplier;

import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;

/**
 * REST endpoint every client obtains a session id from: a browser page whose tab holds none, a desktop or mobile app.
 * <p>
 * Returns a JSON payload with {@code appId} (server-signed), each call its own, so two pages that load at the same
 * instant never share one; the channel key is agreed on the WebSocket itself.
 * <p>
 * Endpoint: {@code GET /<context>/api/session/init}
 * <p>
 * Answers {@code 503 {"error":"capacity_exceeded"}} while the host holds its most sessions, and
 * {@code 429 {"error":"too_many_requests"}}, with {@code Retry-After}, to an address past the ids it may take per
 * minute ({@link RemoteApplicationRegistry#setSessionInitsPerMinute}).
 */
public final class SessionInitController {

    private final RemoteApplicationRegistry<?> registry;
    private final RemoteAppSecurity security;
    private final BooleanSupplier atCapacity;
    private final TrustedProxies proxies;

    /** Believes no {@code X-Real-IP}: the request's address is the client's. */
    public SessionInitController(RemoteApplicationRegistry<?> registry) {
        this(registry, TrustedProxies.NONE);
    }

    /** @param proxies the proxies in front whose {@code X-Real-IP} names the client */
    public SessionInitController(RemoteApplicationRegistry<?> registry, TrustedProxies proxies) {
        this.registry = registry;
        this.security = registry.getSecurity();
        this.atCapacity = registry::isFull;
        this.proxies = Objects.requireNonNull(proxies, "proxies");
    }

    /**
     * Registers the session-init endpoint for all context paths.
     */
    public void configure(JavalinConfig config, String... contextPaths) {
        // Root-level (no context prefix)
        config.routes.get("/api/session/init", this::handle);

        for (String ctx : contextPaths) {
            config.routes.get("/" + ctx + "/api/session/init", this::handle);
        }
    }

    private void handle(Context ctx) {
        IndexHtmlController.noCache(ctx);

        ctx.contentType("application/json");
        if (atCapacity.getAsBoolean()) {
            ctx.status(503).result("{\"error\":\"capacity_exceeded\"}");
            return;
        }
        var address = this.proxies.clientAddress(ctx.req()
                .getRemoteAddr(), ctx.header(TrustedProxies.HEADER));
        var wait = this.registry.admitSessionInit(address);
        if (wait > 0) {
            ctx.header("Retry-After", Long.toString(wait));
            ctx.status(429).result("{\"error\":\"too_many_requests\"}");
            return;
        }

        ctx.result("{\"appId\":\"" + security.newSessionId() + "\"}");
    }
}
