package br.com.wdc.framework.api.server.javalin;

import br.com.wdc.framework.commons.net.TrustedProxies;
import io.javalin.config.JavalinConfig;

/**
 * The client's address on every route of a server: what {@code ctx.ip()} answers, and so what an action's per-address
 * limit counts. Behind a proxy, the address that connects is the proxy's; the proxy tells the client's in
 * {@link TrustedProxies#HEADER}, which it overwrites. That header is believed only on a connection from one of the
 * {@link TrustedProxies}: from anyone else, it is whatever the client sent.
 *
 * <pre>
 * Javalin.create(config -&gt; ClientAddress.install(config, new TrustedProxies(List.of("172.30.0.10"))));
 * </pre>
 */
public final class ClientAddress {

    private ClientAddress() {
        // prevent instantiation
    }

    /** Makes {@code ctx.ip()} the client's address, by {@code proxies}, on every route of {@code config}. */
    public static void install(JavalinConfig config, TrustedProxies proxies) {
        config.contextResolver.ip = ctx -> {
            var peer = ctx.req()
                    .getRemoteAddr();
            var client = proxies.clientAddress(peer, ctx.header(TrustedProxies.HEADER));
            return client != null ? client : peer;
        };
    }
}
