package br.com.wdc.framework.cube.remote.javalin;

import org.apache.commons.lang3.StringUtils;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.remote.WebSocketConnection;
import io.javalin.websocket.WsContext;

/** A Javalin WebSocket as the connection of a remote session. */
final class JavalinWebSocketConnection implements WebSocketConnection {

    private static final Log LOG = Log.getLogger(JavalinWebSocketConnection.class);

    private final WsContext context;
    private final String clientIp;

    JavalinWebSocketConnection(WsContext context) {
        this.context = context;
        this.clientIp = resolveClientIp(context);
    }

    @Override
    public String id() {
        return this.context.sessionId();
    }

    @Override
    public void sendText(String text) {
        this.context.send(text);
    }

    @Override
    public void close(int code, String reason) {
        if (this.context.session.isOpen()) {
            this.context.closeSession(code, reason);
        }
    }

    @Override
    public String clientIp() {
        return this.clientIp;
    }

    private static String resolveClientIp(WsContext ctx) {
        // X-Real-IP, which the proxy in front overwrites with the address that connected to it. The first item of
        // X-Forwarded-For will not do: a proxy appends to what the client sent, so the client chooses it.
        var realIp = ctx.header("X-Real-IP");
        if (StringUtils.isNotBlank(realIp)) {
            return realIp.trim();
        }
        try {
            // Jetty 12 (websocket-jetty-api 12.x): getRemoteSocketAddress(), not getRemoteAddress().
            if (ctx.session.getRemoteSocketAddress() instanceof java.net.InetSocketAddress isa
                    && isa.getAddress() != null) {
                return isa.getAddress().getHostAddress();
            }
        } catch (Exception e) {
            LOG.debug("Could not resolve the WebSocket remote IP", e);
        }
        return null;
    }
}
