package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.typedarrays.Int8Array;

import br.com.wdc.framework.cube.remote.bridge.teavm.interop.Console;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.JsIntConsumer;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.JsObjectConsumer;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.JsRunnable;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.JsStringConsumer;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.Timers;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.WebCrypto;

/** The {@link Browser} of a page compiled by TeaVM: the browser's own APIs. */
final class JsBrowser implements Browser {

    // :: WebSocket

    private static final class JsSocket implements Socket {

        private final JSObject ws;

        JsSocket(JSObject ws) {
            this.ws = ws;
        }

        @Override
        public void send(String text) {
            sendToSocket(ws, text);
        }

        @Override
        public void sendBinary(byte[] frame) {
            sendBytesToSocket(ws, Int8Array.copyFromJavaArray(frame));
        }

        @Override
        public void close() {
            closeSocket(ws);
        }

        @Override
        public boolean isOpen() {
            return isSocketOpen(ws);
        }

        @Override
        public boolean isOpenOrConnecting() {
            return isSocketOpenOrConnecting(ws);
        }
    }

    /** A browser's {@code File}: its bytes read through {@code Blob.slice} and {@code arrayBuffer}. */
    private record JsFile(JSObject file) implements ClientFile {

        @Override
        public String name() {
            return fileName(file);
        }

        @Override
        public double size() {
            return fileSize(file);
        }

        @Override
        public String type() {
            return fileType(file);
        }

        @Override
        public void read(double start, double end, Consumer<byte[]> onBytes, Runnable onError) {
            readFile(file, start, end, (JsObjectConsumer) bytes -> onBytes.accept(((Int8Array) bytes).copyToJavaArray()),
                    (JsRunnable) onError::run);
        }
    }

    @Override
    public ClientFile clientFile(JSObject file) {
        return new JsFile(file);
    }

    @Override
    public void openDownload(String url, String name, boolean inline) {
        clickLink(url, name, inline);
    }

    @Override
    public Socket openSocket(String url, SocketListener listener) {
        var ws = createWebSocket(url);
        setupWebSocket(ws,
                (JsRunnable) listener::onOpen,
                (JsIntConsumer) listener::onClose,
                (JsRunnable) listener::onError,
                (JsStringConsumer) listener::onMessage);
        return new JsSocket(ws);
    }

    // :: Timers

    @Override
    public int setTimeout(Runnable task, int delay) {
        return Timers.setTimeout((Timers.TimerCallback) task::run, delay);
    }

    @Override
    public void clearTimeout(int id) {
        Timers.clearTimeout(id);
    }

    @Override
    public int setInterval(Runnable task, int delay) {
        return Timers.setInterval((Timers.TimerCallback) task::run, delay);
    }

    @Override
    public void clearInterval(int id) {
        Timers.clearInterval(id);
    }

    // :: Cryptography

    @Override
    public void newKeyPair(BiConsumer<JSObject, String> onPair, Consumer<String> onError) {
        WebCrypto.newKeyPair(onPair::accept, onError::accept);
    }

    @Override
    public void deriveKey(JSObject keyPair, String peerKey, String sessionId, Consumer<JSObject> onKey,
            Consumer<String> onError) {
        WebCrypto.deriveKey(keyPair, peerKey, sessionId, onKey::accept, onError::accept);
    }

    @Override
    public void cipher(JSObject key, String text, Consumer<String> callback) {
        WebCrypto.cipher(key, text, callback::accept);
    }

    @Override
    public void decipher(JSObject key, String value, Consumer<String> callback) {
        WebCrypto.decipher(key, value, callback::accept);
    }

    // :: Storage

    @Override
    public String sessionItem(String key) {
        return getSessionItem(key);
    }

    @Override
    public void setSessionItem(String key, String value) {
        putSessionItem(key, value);
    }

    @Override
    public void removeSessionItem(String key) {
        deleteSessionItem(key);
    }

    @Override
    public String localItem(String key) {
        return getLocalItem(key);
    }

    @Override
    public void setLocalItem(String key, String value) {
        putLocalItem(key, value);
    }

    // :: The page

    @Override
    public String locationProtocol() {
        return getLocationProtocol();
    }

    @Override
    public String locationHost() {
        return getLocationHost();
    }

    @Override
    public String locationHash() {
        return getLocationHash();
    }

    @Override
    public String language() {
        return getLanguage();
    }

    @Override
    public String timeZone() {
        return getTimeZone();
    }

    @Override
    public void pushHash(String hash) {
        historyPushState(hash);
    }

    @Override
    public void replaceHash(String hash) {
        historyReplaceState(hash);
    }

    @Override
    public List<String> historyTrail() {
        var trail = getHistoryTrail();
        return trail.isEmpty() ? List.of() : List.of(trail.split("\n", -1));
    }

    @Override
    public void go(int delta) {
        historyGo(delta);
    }

    @Override
    public void back() {
        historyBack();
    }

    @Override
    public void onPopState(Runnable listener) {
        addPopStateListener(listener::run);
    }

    @Override
    public void onVisible(Runnable listener) {
        addVisibleListener(listener::run);
    }

    @Override
    public void reload() {
        reloadPage();
    }

    @Override
    public void requestSessionId(Consumer<String> callback) {
        fetchSessionId(callback::accept);
    }

    // :: Console

    @Override
    public void log(String message) {
        Console.log(message);
    }

    @Override
    public void warn(String message) {
        Console.warn(message);
    }

    @Override
    public void error(String message) {
        Console.error(message);
    }

    // :: JS interop

    @JSBody(params = { "url" }, script = ""
            + "var s = new WebSocket(url, ['wdc']);"
            + "s.withCredentials = true;"
            + "return s;")
    private static native JSObject createWebSocket(String url);

    @JSBody(params = { "ws", "onOpen", "onClose", "onError", "onMessage" }, script = ""
            + "ws.onopen = onOpen;"
            + "ws.onclose = function(e) { onClose(e.code); };"
            + "ws.onerror = onError;"
            + "ws.onmessage = function(e) { onMessage(e.data); };")
    private static native void setupWebSocket(JSObject ws, JsRunnable onOpen, JsIntConsumer onClose,
            JsRunnable onError, JsStringConsumer onMessage);

    @JSBody(params = { "ws", "data" }, script = "ws.send(data);")
    private static native void sendToSocket(JSObject ws, String data);

    @JSBody(params = { "ws", "data" }, script = "ws.send(data.buffer);")
    private static native void sendBytesToSocket(JSObject ws, Int8Array data);

    @JSBody(params = { "file" }, script = "return file.name || '';")
    private static native String fileName(JSObject file);

    @JSBody(params = { "file" }, script = "return file.size;")
    private static native double fileSize(JSObject file);

    @JSBody(params = { "file" }, script = "return file.type || '';")
    private static native String fileType(JSObject file);

    @JSBody(params = { "file", "start", "end", "onBytes", "onError" }, script = ""
            + "file.slice(start, end).arrayBuffer().then("
            + "function(b) { onBytes(new Int8Array(b)); }, function() { onError(); });")
    private static native void readFile(JSObject file, double start, double end, JsObjectConsumer onBytes,
            JsRunnable onError);

    @JSBody(params = { "url", "name", "inline" }, script = ""
            + "var a = document.createElement('a');"
            + "a.href = url;"
            + "if (inline) { a.target = '_blank'; a.rel = 'noopener'; } else { a.download = name; }"
            + "a.style.display = 'none';"
            + "document.body.appendChild(a);"
            + "a.click();"
            + "a.remove();")
    private static native void clickLink(String url, String name, boolean inline);

    @JSBody(params = { "ws" }, script = "ws.close();")
    private static native void closeSocket(JSObject ws);

    @JSBody(params = { "ws" }, script = "return ws.readyState === 1;")
    private static native boolean isSocketOpen(JSObject ws);

    @JSBody(params = { "ws" }, script = "return ws.readyState === 0 || ws.readyState === 1;")
    private static native boolean isSocketOpenOrConnecting(JSObject ws);

    @JSBody(params = { "key" }, script = "try { return sessionStorage.getItem(key); } catch(e) { return null; }")
    private static native String getSessionItem(String key);

    @JSBody(params = { "key", "val" }, script = "try { sessionStorage.setItem(key, val); } catch(e) {}")
    private static native void putSessionItem(String key, String val);

    @JSBody(params = { "key" }, script = "try { sessionStorage.removeItem(key); } catch(e) {}")
    private static native void deleteSessionItem(String key);

    @JSBody(params = { "key" }, script = "try { return localStorage.getItem(key); } catch(e) { return null; }")
    private static native String getLocalItem(String key);

    @JSBody(params = { "key", "val" }, script = "try { localStorage.setItem(key, val); } catch(e) {}")
    private static native void putLocalItem(String key, String val);

    @JSBody(params = {}, script = "return location.protocol;")
    private static native String getLocationProtocol();

    @JSBody(params = {}, script = "return location.host;")
    private static native String getLocationHost();

    @JSBody(params = {}, script = "return location.hash || '';")
    private static native String getLocationHash();

    @JSBody(params = {}, script = "return (typeof navigator !== 'undefined' && navigator.language) || null;")
    private static native String getLanguage();

    @JSBody(params = {}, script = ""
            + "try { return Intl.DateTimeFormat().resolvedOptions().timeZone || null; }"
            + " catch (e) { return null; }")
    private static native String getTimeZone();

    @JSBody(params = { "hash" }, script = ""
            + "var state = history.state;"
            + " var trail = state && Array.isArray(state.trail) ? state.trail : [];"
            + " history.pushState({ trail: trail.concat([location.hash]).slice(-32) }, '', hash);")
    private static native void historyPushState(String hash);

    @JSBody(params = { "hash" }, script = "history.replaceState(history.state, '', hash);")
    private static native void historyReplaceState(String hash);

    /** The trail's hashes joined by line breaks, which no hash holds; {@code ""} for none. */
    @JSBody(params = {}, script = ""
            + "var state = history.state;"
            + " return state && Array.isArray(state.trail) ? state.trail.join('\\n') : '';")
    private static native String getHistoryTrail();

    @JSBody(params = { "delta" }, script = "history.go(delta);")
    private static native void historyGo(int delta);

    @JSBody(params = {}, script = "history.back();")
    private static native void historyBack();

    @JSBody(params = {}, script = "location.reload();")
    private static native void reloadPage();

    @JSBody(params = { "listener" }, script = "window.addEventListener('popstate', function() { listener(); });")
    private static native void addPopStateListener(JsRunnable listener);

    @JSBody(params = { "listener" }, script = ""
            + "document.addEventListener('visibilitychange', function() {"
            + "  if (!document.hidden) { listener(); }"
            + "});")
    private static native void addVisibleListener(JsRunnable listener);

    /** Calls back with the session id the host gives, or with an empty string when it gives none. */
    @JSBody(params = { "callback" }, script = """
            var timeout = new AbortController();
            var timer = setTimeout(function() { timeout.abort(); }, 10000);
            fetch('/api/session/init', { cache: 'no-store', signal: timeout.signal })
                .then(function(answer) {
                    if (!answer.ok) {
                        console.warn('[session] no session id from the host: HTTP ' + answer.status);
                        return {};
                    }
                    return answer.json();
                })
                .then(function(json) {
                    clearTimeout(timer);
                    var appId = json && typeof json.appId === 'string' ? json.appId : '';
                    callback(appId);
                }, function(e) {
                    clearTimeout(timer);
                    console.warn('[session] no session id from the host:', e);
                    callback('');
                });
            """)
    private static native void fetchSessionId(JsStringConsumer callback);
}
