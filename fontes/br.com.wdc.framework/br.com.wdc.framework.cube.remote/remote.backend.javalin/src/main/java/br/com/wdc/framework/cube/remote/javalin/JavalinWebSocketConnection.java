package br.com.wdc.framework.cube.remote.javalin;

import java.io.IOException;
import java.io.UncheckedIOException;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.cube.remote.WebSocketConnection;
import io.javalin.websocket.WsContext;

/** A Javalin WebSocket as the connection of a remote session. */
final class JavalinWebSocketConnection implements WebSocketConnection {

    private static final Log LOG = Log.getLogger(JavalinWebSocketConnection.class);

    private final WsContext context;
    private final String clientIp;

    JavalinWebSocketConnection(WsContext context, TrustedProxies proxies) {
        this.context = context;
        this.clientIp = resolveClientIp(context, proxies);
    }

    @Override
    public String id() {
        return this.context.sessionId();
    }

    /** One message at a time on the socket, whole; none on a closed one. */
    @Override
    public synchronized void sendText(String text) {
        if (!this.context.session.isOpen()) {
            throw new UncheckedIOException(new IOException("The WebSocket is closed"));
        }
        this.context.send(text);
    }

    @Override
    public boolean isOpen() {
        return this.context.session.isOpen();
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

    /**
     * The client's address: the {@code X-Real-IP} the proxy in front overwrote, when the socket comes from one of the
     * {@code proxies}; the socket's own address otherwise. The first item of {@code X-Forwarded-For} will not do: a
     * proxy appends to what the client sent, so the client chooses it.
     */
    private static String resolveClientIp(WsContext ctx, TrustedProxies proxies) {
        String peer = null;
        try {
            // Jetty 12 (websocket-jetty-api 12.x): getRemoteSocketAddress(), not getRemoteAddress().
            if (ctx.session.getRemoteSocketAddress() instanceof java.net.InetSocketAddress isa
                    && isa.getAddress() != null) {
                peer = isa.getAddress()
                        .getHostAddress();
            }
        } catch (Exception e) {
            LOG.debug("Could not resolve the WebSocket remote IP", e);
        }
        return proxies.clientAddress(peer, ctx.header(TrustedProxies.HEADER));
    }
}
