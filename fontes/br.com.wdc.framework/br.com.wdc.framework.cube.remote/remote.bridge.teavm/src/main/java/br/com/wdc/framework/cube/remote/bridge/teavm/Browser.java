package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.teavm.jso.JSObject;

/**
 * What the bridge asks of the page it runs in: its WebSocket, timers, cryptography, the tab's own keys, its address
 * and history, and the console. {@link JsBrowser} is the browser's, through TeaVM; a test supplies its own, which lets
 * the protocol ({@link FlushRequestContext}, {@link ScopeCoordinator}, {@link ReconnectController}) run on the JVM.
 * Every callback comes in a task of its own, as the browser calls them.
 */
public interface Browser {

    /** An open or opening WebSocket. */
    interface Socket {

        void send(String text);

        /** Sends a binary frame (a file's piece). */
        void sendBinary(byte[] frame);

        void close();

        /** Whether it is open ({@code readyState === 1}). */
        boolean isOpen();

        /** Whether it is opening or open ({@code readyState} 0 or 1). */
        boolean isOpenOrConnecting();
    }

    /** What a WebSocket tells. */
    interface SocketListener {

        void onOpen();

        void onClose(int code);

        void onError();

        void onMessage(String data);
    }

    // :: WebSocket

    /** Opens a WebSocket at {@code url}, with the subprotocol {@code wdc}. */
    Socket openSocket(String url, SocketListener listener);

    // :: Timers

    int setTimeout(Runnable task, int delay);

    void clearTimeout(int id);

    int setInterval(Runnable task, int delay);

    void clearInterval(int id);

    // :: Cryptography (docs/bridge-skeleton-protocol.md §6)

    /**
     * A new ephemeral ECDH P-256 key pair: {@code onPair} gets the pair (opaque) and its public key, Base64 of the
     * SubjectPublicKeyInfo; {@code onError} gets the reason when the page has no cryptography (no Web Crypto, and no
     * fallback).
     */
    void newKeyPair(BiConsumer<JSObject, String> onPair, Consumer<String> onError);

    /** The connection key: HKDF-SHA256 over the ECDH secret, the session id as salt; an AES-256-GCM key. */
    void deriveKey(JSObject keyPair, String peerKey, String sessionId, Consumer<JSObject> onKey,
            Consumer<String> onError);

    /** {@code Base64(IV ‖ ciphertext ‖ tag)}, or an empty string when ciphering fails. */
    void cipher(JSObject key, String text, Consumer<String> callback);

    /** The text, or an empty string when the value does not authenticate. */
    void decipher(JSObject key, String value, Consumer<String> callback);

    // :: The tab (sessionStorage, outside any namespace) and the site (localStorage)

    String sessionItem(String key);

    void setSessionItem(String key, String value);

    void removeSessionItem(String key);

    String localItem(String key);

    void setLocalItem(String key, String value);

    // :: Files

    /** A file the user chose, a browser's {@code File} (or {@code Blob}), read a piece at a time. */
    ClientFile clientFile(JSObject file);

    /** Saves the file at {@code url} under {@code name}, or opens it in a tab of its own when {@code inline}. */
    void openDownload(String url, String name, boolean inline);

    // :: The page

    /** {@code location.protocol}, as {@code "https:"}. */
    String locationProtocol();

    /** {@code location.host}. */
    String locationHost();

    /** {@code location.hash}, with its {@code #}; empty when there is none. */
    String locationHash();

    /** The browser's language ({@code navigator.language}); {@code null} when it has none. */
    String language();

    /** The browser's time zone ({@code Intl.DateTimeFormat().resolvedOptions().timeZone}); {@code null} when it has none. */
    String timeZone();

    /**
     * A new entry of the history at {@code hash} ({@code history.pushState}); the entry keeps, in its state, the hashes
     * of the entries before it: those the entry it was made from kept, and that entry's, the last 32.
     */
    void pushHash(String hash);

    /** {@code hash} in the place of the history's current entry ({@code history.replaceState}), its state kept. */
    void replaceHash(String hash);

    /** The hashes of the entries before the current one, the first to the last, as {@link #pushHash} kept them. */
    List<String> historyTrail();

    /** One entry back in the history ({@code history.back()}); the page hears it as a {@code popstate}. */
    void back();

    /** That many entries forward in the history, back when negative ({@code history.go}): a {@code popstate}. */
    void go(int delta);

    /** Calls {@code listener} when the user moves in the history (Back, Forward: {@code popstate}). */
    void onPopState(Runnable listener);

    /** Calls {@code listener} when the page becomes visible again ({@code visibilitychange}, {@code document.hidden} false). */
    void onVisible(Runnable listener);

    void reload();

    /**
     * Asks the host for a session id ({@code GET /api/session/init}); calls back with it, or with an empty string when
     * the host gives none.
     */
    void requestSessionId(Consumer<String> callback);

    // :: Console

    void log(String message);

    void warn(String message);

    void error(String message);
}
