package br.com.wdc.framework.cube.remote.bridge.java;

import java.net.URI;
import java.nio.ByteBuffer;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * How a {@link HostClientSession} opens its sockets: the JDK's WebSocket ({@link #JDK}), or a fake one a test drives.
 */
interface Transport {

    /** The subprotocol of the remote protocol's socket. */
    String SUBPROTOCOL = "wdc";

    /** Opens a socket to {@code uri}; what happens on it goes to {@code listener}, on the transport's threads. */
    Socket open(URI uri, Listener listener);

    /** One socket. */
    interface Socket {

        /** Sends a text, after the ones sent before it. */
        void send(String text);

        /** Sends a binary frame (a file's piece), after what was sent before it. */
        void sendBinary(ByteBuffer frame);

        /** Closes the socket; the listener hears nothing more of it. */
        void close(int code, String reason);
    }

    /** What happens on a socket. */
    interface Listener {

        void onOpen();

        void onText(String text);

        /** The socket closed with {@code code}. */
        void onClose(int code);

        /** The socket failed: it is gone. */
        void onError(Throwable error);
    }

    /** The JDK's WebSocket ({@code java.net.http}). */
    Transport JDK = new Transport() {

        private final HttpClient http = HttpClient.newHttpClient();

        @Override
        public Socket open(URI uri, Listener listener) {
            var opening = http.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .subprotocols(SUBPROTOCOL)
                    .buildAsync(uri, new JdkListener(listener));
            // on another thread: the session holds the socket by the time it hears of it
            opening.whenCompleteAsync((ws, failed) -> {
                if (failed != null) {
                    listener.onError(failed);
                }
            });
            return new JdkSocket(opening);
        }
    };

    /** A JDK socket: each text waits for the one before it, as the JDK's WebSocket requires. */
    final class JdkSocket implements Socket {

        private CompletableFuture<?> last;
        private final CompletableFuture<WebSocket> ws;

        JdkSocket(CompletableFuture<WebSocket> ws) {
            this.ws = ws;
            this.last = ws;
        }

        @Override
        public synchronized void send(String text) {
            last = last.thenCompose(any -> ws.join()
                    .sendText(text, true))
                    .exceptionally(failed -> null);
        }

        @Override
        public synchronized void sendBinary(ByteBuffer frame) {
            last = last.thenCompose(any -> ws.join()
                    .sendBinary(frame, true))
                    .exceptionally(failed -> null);
        }

        @Override
        public void close(int code, String reason) {
            ws.thenAccept(socket -> socket.sendClose(code, reason)
                    .exceptionally(failed -> {
                        socket.abort();
                        return null;
                    }));
        }
    }

    /** Joins the parts of each text and hands the whole on. */
    final class JdkListener implements WebSocket.Listener {

        private final Listener listener;
        private final StringBuilder parts = new StringBuilder();

        JdkListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
            listener.onOpen();
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            parts.append(data);
            if (last) {
                var text = parts.toString();
                parts.setLength(0);
                listener.onText(text);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            listener.onClose(statusCode);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            listener.onError(error);
        }
    }
}
