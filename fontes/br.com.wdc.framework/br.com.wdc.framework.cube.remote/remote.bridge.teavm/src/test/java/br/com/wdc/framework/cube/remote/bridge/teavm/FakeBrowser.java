package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.crypto.spec.SecretKeySpec;

import org.teavm.jso.JSObject;

/**
 * A page of a test on the JVM: one {@link Browser}, with time of its own (nothing runs until the test lets it), fake
 * WebSockets, the protocol's cryptography ({@link TestCrypto}), and the {@link Tab} it is open in, whose storage and
 * history outlive a reload. Every callback runs in a task of its own, as in the browser.
 */
final class FakeBrowser implements Browser {

    /** A browser tab: what outlives a page's reload. */
    static final class Tab {

        final Map<String, String> sessionItems = new LinkedHashMap<>();
        final Map<String, String> localItems = new LinkedHashMap<>();
        final MemoryStorage sessionStore = new MemoryStorage();
        final MemoryStorage persistentStore = new MemoryStorage();
        /** The history's entries (each a hash, {@code ""} for none) and the one the tab is at. */
        final List<String> entries = new ArrayList<>(List.of(""));
        /** For each entry, the hashes of the entries before it, as its push kept them (none for the first). */
        final List<List<String>> trails = new ArrayList<>(List.of(List.of()));
        int index = 0;
        boolean reloaded;
        int sessionIds;

        String hash() {
            return entries.get(index);
        }
    }

    /** The application's storage of one scope, with a secure view of its own. */
    static final class MemoryStorage implements ClientStorage {

        private final Map<String, String> data = new LinkedHashMap<>();
        private final MemoryStorage secure;

        MemoryStorage() {
            this.secure = new MemoryStorage(null);
        }

        private MemoryStorage(Void secureView) {
            this.secure = this;
        }

        @Override
        public ClientStorage secure() {
            return secure;
        }

        @Override
        public String get(String key) {
            return data.get(key);
        }

        @Override
        public void set(String key, String value) {
            data.put(key, value);
        }

        @Override
        public void remove(String key) {
            data.remove(key);
        }

        @Override
        public Map<String, String> all() {
            return new LinkedHashMap<>(data);
        }
    }

    /** A WebSocket of the page: what the client sent on it, newest last. */
    final class FakeSocket implements Socket {

        final String url;
        final SocketListener listener;
        final List<String> sent = new ArrayList<>();
        /** 0 connecting, 1 open, 3 closed. */
        int readyState = 0;

        FakeSocket(String url, SocketListener listener) {
            this.url = url;
            this.listener = listener;
        }

        @Override
        public void send(String text) {
            if (readyState != 1) {
                throw new IllegalStateException("send on a socket that is not open: " + text);
            }
            sent.add(text);
        }

        /** A file's piece, kept as the host reads it: {@code {"binary": {"header", "base64"}}}, no bytes no base64. */
        @Override
        public void sendBinary(byte[] frame) {
            if (readyState != 1) {
                throw new IllegalStateException("send on a socket that is not open");
            }
            int length = (frame[0] & 0xff) << 24 | (frame[1] & 0xff) << 16 | (frame[2] & 0xff) << 8 | frame[3] & 0xff;
            var binary = new LinkedHashMap<String, Object>();
            binary.put("header", JsonParser.parseObject(new String(frame, 4, length, StandardCharsets.UTF_8)));
            if (frame.length > 4 + length) {
                binary.put("base64", Base64.getEncoder()
                        .encodeToString(Arrays.copyOfRange(frame, 4 + length, frame.length)));
            }
            sent.add(JsonParser.stringify(Map.of("binary", binary)));
        }

        @Override
        public void close() {
            if (readyState == 3) {
                return;
            }
            readyState = 3;
            setTimeout(() -> listener.onClose(1000), 0);
        }

        @Override
        public boolean isOpen() {
            return readyState == 1;
        }

        @Override
        public boolean isOpenOrConnecting() {
            return readyState == 0 || readyState == 1;
        }
    }

    record Pair(KeyPair keys) implements JSObject {
    }

    record Key(SecretKeySpec spec) implements JSObject {
    }

    private static final class Task {
        final int id;
        final long seq;
        long due;
        final Runnable action;
        final int interval;

        Task(int id, long seq, long due, Runnable action, int interval) {
            this.id = id;
            this.seq = seq;
            this.due = due;
            this.action = action;
            this.interval = interval;
        }
    }

    final Tab tab;
    /** Making the key pair of a connection fails, whatever the cryptography. */
    final boolean keyPairFails;
    final List<FakeSocket> sockets = new ArrayList<>();
    final List<String> console = new ArrayList<>();
    private final List<Runnable> popStateListeners = new ArrayList<>();
    private final List<Runnable> visibleListeners = new ArrayList<>();
    private final List<Task> tasks = new ArrayList<>();
    private long now;
    private long seq;
    private int nextId = 1;

    FakeBrowser(Tab tab, boolean keyPairFails) {
        this.tab = tab;
        this.keyPairFails = keyPairFails;
    }

    // :: Time

    /** Runs every task due now, and the ones they schedule for now. */
    void runUntilIdle() {
        advance(0);
    }

    /** Lets {@code ms} go by, running each task when it is due. */
    void advance(long ms) {
        long target = now + ms;
        for (int guard = 0; guard < 100_000; guard++) {
            Task next = null;
            for (var task : tasks) {
                if (task.due <= target && (next == null || task.due < next.due
                        || task.due == next.due && task.seq < next.seq)) {
                    next = task;
                }
            }
            if (next == null) {
                now = target;
                return;
            }
            now = Math.max(now, next.due);
            if (next.interval > 0) {
                next.due = now + next.interval;
            } else {
                tasks.remove(next);
            }
            next.action.run();
        }
        throw new IllegalStateException("the page never went idle");
    }

    /** The page is gone (a reload): nothing it scheduled runs. */
    void discard() {
        tasks.clear();
    }

    /** Back (the user's, or the page's own): the tab moves to the entry before, and the page is told. */
    @Override
    public void back() {
        go(-1);
    }

    /** That many entries forward, back when negative: the tab moves there, and the page is told. */
    @Override
    public void go(int delta) {
        var to = tab.index + delta;
        if (to < 0 || to >= tab.entries.size()) {
            throw new IllegalStateException("no entry " + delta + " away");
        }
        tab.index = to;
        for (var listener : popStateListeners) {
            setTimeout(listener, 0);
        }
    }

    // :: Browser

    @Override
    public Socket openSocket(String url, SocketListener listener) {
        var socket = new FakeSocket(url, listener);
        sockets.add(socket);
        setTimeout(() -> {
            if (socket.readyState == 0) {
                socket.readyState = 1;
                listener.onOpen();
            }
        }, 0);
        return socket;
    }

    @Override
    public int setTimeout(Runnable task, int delay) {
        int id = nextId++;
        tasks.add(new Task(id, seq++, now + Math.max(0, delay), task, 0));
        return id;
    }

    @Override
    public void clearTimeout(int id) {
        tasks.removeIf(task -> task.id == id);
    }

    @Override
    public int setInterval(Runnable task, int delay) {
        int id = nextId++;
        tasks.add(new Task(id, seq++, now + delay, task, Math.max(1, delay)));
        return id;
    }

    @Override
    public void clearInterval(int id) {
        clearTimeout(id);
    }

    @Override
    public void newKeyPair(BiConsumer<JSObject, String> onPair, Consumer<String> onError) {
        if (keyPairFails) {
            setTimeout(() -> onError.accept("the key pair of the connection cannot be made"), 0);
            return;
        }
        var pair = TestCrypto.newKeyPair();
        setTimeout(() -> onPair.accept(new Pair(pair), TestCrypto.publicKey(pair)), 0);
    }

    @Override
    public void deriveKey(JSObject keyPair, String peerKey, String sessionId, Consumer<JSObject> onKey,
            Consumer<String> onError) {
        setTimeout(() -> {
            try {
                onKey.accept(new Key(TestCrypto.deriveKey(((Pair) keyPair).keys().getPrivate(), peerKey, sessionId)));
            } catch (GeneralSecurityException | IllegalArgumentException e) {
                onError.accept(String.valueOf(e));
            }
        }, 0);
    }

    @Override
    public void cipher(JSObject key, String text, Consumer<String> callback) {
        var ciphered = TestCrypto.cipher(((Key) key).spec(), text);
        setTimeout(() -> callback.accept(ciphered), 0);
    }

    @Override
    public void decipher(JSObject key, String value, Consumer<String> callback) {
        var text = TestCrypto.decipher(((Key) key).spec(), value);
        setTimeout(() -> callback.accept(text != null ? text : ""), 0);
    }

    @Override
    public String sessionItem(String key) {
        return tab.sessionItems.get(key);
    }

    @Override
    public void setSessionItem(String key, String value) {
        tab.sessionItems.put(key, value);
    }

    @Override
    public void removeSessionItem(String key) {
        tab.sessionItems.remove(key);
    }

    @Override
    public String localItem(String key) {
        return tab.localItems.get(key);
    }

    @Override
    public void setLocalItem(String key, String value) {
        tab.localItems.put(key, value);
    }

    @Override
    public String locationProtocol() {
        return "https:";
    }

    /** The reads of the files chosen as held, waiting for {@link #releaseFiles}. */
    private final List<Runnable> heldReads = new ArrayList<>();

    /** Whether the reads of held files wait: from a pick of a held file until {@link #releaseFiles}. */
    boolean holdingFiles;

    /** The reads of the files chosen as held go on, and so do the ones after. */
    void releaseFiles() {
        holdingFiles = false;
        var reads = new ArrayList<>(heldReads);
        heldReads.clear();
        reads.forEach(read -> setTimeout(read, 0));
    }

    /**
     * A file of the test's: its bytes come in a task of their own, as a browser reads a {@code File}; a held one's only
     * once {@link #releaseFiles} is called.
     */
    final class FakeFile implements ClientFile {

        final String name;
        final String type;
        final byte[] bytes;
        boolean held;

        FakeFile(String name, String type, byte[] bytes) {
            this.name = name;
            this.type = type;
            this.bytes = bytes;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public double size() {
            return bytes.length;
        }

        @Override
        public String type() {
            return type;
        }

        @Override
        public void read(double start, double end, Consumer<byte[]> onBytes, Runnable onError) {
            Runnable read = () -> onBytes.accept(Arrays.copyOfRange(bytes, (int) start, (int) end));
            if (held && holdingFiles) {
                heldReads.add(read);
            } else {
                setTimeout(read, 0);
            }
        }
    }

    /** The downloads the page saved or opened: {@code <url> <name>}, or {@code <url> inline}. */
    final List<String> downloads = new ArrayList<>();

    @Override
    public ClientFile clientFile(JSObject file) {
        throw new UnsupportedOperationException("a test chooses FakeFiles");
    }

    @Override
    public void openDownload(String url, String name, boolean inline) {
        downloads.add(url + " " + (inline ? "inline" : name));
    }

    @Override
    public String locationHost() {
        return "localhost";
    }

    @Override
    public String locationHash() {
        return tab.hash();
    }

    @Override
    public String language() {
        return null;
    }

    @Override
    public String timeZone() {
        return null;
    }

    @Override
    public void pushHash(String hash) {
        while (tab.entries.size() > tab.index + 1) {
            tab.entries.remove(tab.entries.size() - 1);
        }
        while (tab.trails.size() > tab.index + 1) {
            tab.trails.remove(tab.trails.size() - 1);
        }
        var trail = new ArrayList<>(tab.trails.get(tab.index));
        trail.add(tab.hash());
        tab.trails.add(List.copyOf(trail.subList(Math.max(0, trail.size() - 32), trail.size())));
        tab.entries.add(hash);
        tab.index++;
    }

    @Override
    public List<String> historyTrail() {
        return tab.trails.get(tab.index);
    }

    @Override
    public void replaceHash(String hash) {
        tab.entries.set(tab.index, hash);
    }

    @Override
    public void onPopState(Runnable listener) {
        popStateListeners.add(listener);
    }

    @Override
    public void onVisible(Runnable listener) {
        visibleListeners.add(listener);
    }

    /** The page comes back on screen: what listens for it is called, each in a task of its own. */
    void becomeVisible() {
        for (var listener : visibleListeners) {
            setTimeout(listener, 0);
        }
    }

    @Override
    public void reload() {
        tab.reloaded = true;
    }

    @Override
    public void requestSessionId(Consumer<String> callback) {
        var id = "session-" + ++tab.sessionIds;
        setTimeout(() -> callback.accept(id), 0);
    }

    @Override
    public void log(String message) {
        console.add("log: " + message);
    }

    @Override
    public void warn(String message) {
        console.add("warn: " + message);
    }

    @Override
    public void error(String message) {
        console.add("error: " + message);
    }
}
