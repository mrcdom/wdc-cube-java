package br.com.wdc.framework.cube.remote.javalin;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.cube.remote.RemoteApplication;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.framework.cube.remote.RemoteApplicationRegistry;
import br.com.wdc.framework.cube.remote.RemoteDispatcher;
import io.javalin.config.JavalinConfig;
import io.javalin.websocket.WsBinaryMessageContext;
import io.javalin.websocket.WsCloseContext;
import io.javalin.websocket.WsConnectContext;
import io.javalin.websocket.WsContext;
import io.javalin.websocket.WsErrorContext;
import io.javalin.websocket.WsMessageContext;

/**
 * The WebSocket route of the remote sessions, {@code /dispatcher/{route}} (and {@code /<ctx>/dispatcher/{route}}), the
 * route of the session's id ({@link RemoteAppSecurity#routeOf}), which opens nothing: hands each socket, message and
 * close to the {@link RemoteDispatcher}, which speaks the protocol and takes the session once the handshake proves its
 * whole id, and keeps the socket alive with pings. A socket the {@link UpgradePolicy} refuses never opens.
 */
public final class DispatcherController {

    private static final Log LOG = Log.getLogger(DispatcherController.class);

    private final RemoteDispatcher dispatcher;
    private final TrustedProxies proxies;
    private final UpgradePolicy policy;

    /** Believes no {@code X-Real-IP}: the socket's address is the client's. */
    public DispatcherController(RemoteApplicationRegistry<? extends RemoteApplication> registry) {
        this(registry, TrustedProxies.NONE);
    }

    /**
     * @param proxies the proxies in front whose {@code X-Real-IP} names the client; from any other socket, the header
     *                is not believed
     */
    public DispatcherController(RemoteApplicationRegistry<? extends RemoteApplication> registry,
            TrustedProxies proxies) {
        this(registry, proxies, new UpgradePolicy(proxies));
    }

    /** With the policy of the sockets it takes, which its module configures. */
    DispatcherController(RemoteApplicationRegistry<? extends RemoteApplication> registry, TrustedProxies proxies,
            UpgradePolicy policy) {
        this.dispatcher = new RemoteDispatcher(registry);
        this.proxies = Objects.requireNonNull(proxies, "proxies");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /** Registers the WebSocket route at the root and under each context path. */
    public void configure(JavalinConfig config, String... contextPaths) {
        config.routes.wsBeforeUpgrade("/dispatcher/{route}", this.policy::check);
        config.routes.ws("/dispatcher/{route}", ws -> {
            ws.onConnect(this::handleConnect);
            ws.onMessage(this::handleMessage);
            ws.onBinaryMessage(this::handleBinaryMessage);
            ws.onClose(this::handleClose);
            ws.onError(this::handleError);
        });
        for (String ctx : contextPaths) {
            config.routes.wsBeforeUpgrade("/" + ctx + "/dispatcher/{route}", this.policy::check);
            config.routes.ws("/" + ctx + "/dispatcher/{route}", ws -> {
                ws.onConnect(this::handleConnect);
                ws.onMessage(this::handleMessage);
                ws.onBinaryMessage(this::handleBinaryMessage);
                ws.onClose(this::handleClose);
                ws.onError(this::handleError);
            });
        }
    }

    private static JavalinWebSocketConnection connectionOf(WsContext ctx) {
        return ctx.attribute("wdc.connection");
    }

    private void handleConnect(WsConnectContext ctx) {
        try {
            var connection = new JavalinWebSocketConnection(ctx, this.proxies);
            ctx.attribute("wdc.connection", connection);
            ctx.enableAutomaticPings(15, TimeUnit.SECONDS);
            this.dispatcher.connected(ctx.pathParam("route"), connection);
        } catch (Exception e) {
            LOG.error("Error during WebSocket connect", e);
            try {
                ctx.closeSession();
            } catch (Exception closeErr) {
                LOG.warn("Error closing session", closeErr);
            }
        }
    }

    private void handleMessage(WsMessageContext ctx) {
        try {
            var connection = connectionOf(ctx);
            if (connection != null) {
                this.dispatcher.received(ctx.pathParam("route"), connection, ctx.message());
            }
        } catch (Exception e) {
            LOG.error("Error during WebSocket message", e);
        }
    }

    private void handleBinaryMessage(WsBinaryMessageContext ctx) {
        try {
            var connection = connectionOf(ctx);
            if (connection != null) {
                this.dispatcher.receivedBinary(ctx.pathParam("route"), connection, ctx.data());
            }
        } catch (Exception e) {
            LOG.error("Error during WebSocket binary message", e);
        }
    }

    private void handleClose(WsCloseContext ctx) {
        try {
            ctx.disableAutomaticPings();
            var connection = connectionOf(ctx);
            if (connection != null) {
                this.dispatcher.closed(ctx.pathParam("route"), connection);
            }
        } catch (Exception e) {
            LOG.warn("Error during WebSocket close", e);
        }
    }

    /**
     * An error of the connection itself: the network dropped it (routine), or the client broke the protocol (a frame
     * too large, invalid UTF-8) or went quiet past the idle timeout. Nothing failed in the session, and its user, once
     * reconnected, gets no alert; the connection closes and its close lets go of it.
     */
    private void handleError(WsErrorContext ctx) {
        try {
            ctx.disableAutomaticPings();
            var error = ctx.error();
            var session = RemoteAppSecurity.logName(ctx.pathParam("route"));
            if (RemoteDispatcher.isDisconnection(error)) {
                LOG.debug("WebSocket closed abruptly for session {}: {}", session, error.getMessage());
            } else {
                LOG.warn("WebSocket error for session {}: {}", session, String.valueOf(error));
            }
        } catch (Exception e) {
            LOG.error("Error in WebSocket error handler", e);
        }
    }
}
