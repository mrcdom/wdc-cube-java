package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.spec.SecretKeySpec;

import br.com.wdc.framework.commons.locale.ClientLocale;

/**
 * The client under test, in a tab of its own, and the host's end of its sockets: the harness plays the host. A
 * {@link #start} is a new page in the same tab (a reload); what the client sends is read as the host reads it, with
 * the connection key the host derives from the client's handshake.
 */
final class ClientHarness {

    /** The browser view's keep-alive event, which a client may send at any time. */
    static final String KEEP_ALIVE = ScopeCoordinator.BROWSER_VSID + ":" + FlushRequestContext.KEEP_ALIVE_EVENT;

    final FakeBrowser.Tab tab = new FakeBrowser.Tab();
    FakeBrowser page;
    ScopeCoordinator client;
    FakeBrowser.FakeSocket socket;
    /** The history's length when the page started. */
    int historyBase;
    int historyIndexBase;
    private int seen;
    /** The connection key of the current socket, as the host derived it; {@code null} before its handshake's answer. */
    private SecretKeySpec hostKey;

    /** Starts a page at {@code hash}, in this tab; its socket opens. */
    /** The page's language and time zone, as the fixture gives them; none unless it does. */
    ClientLocale locale = ClientLocale.UNKNOWN;

    void start(String hash, boolean keyPairFails, Map<String, Map<String, String>> kept) {
        if (page != null) {
            page.discard();
        }
        tab.reloaded = false;
        tab.entries.set(tab.index, hash.isEmpty() ? "" : "#" + hash);
        page = new FakeBrowser(tab, keyPairFails);
        client = new ScopeCoordinator(page, "", tab.sessionStore, tab.persistentStore);
        client.locale = () -> locale;
        kept.forEach((scope, entries) -> entries.forEach(storeOf(scope)::set));
        client.start();
        page.runUntilIdle();
        if (page.sockets.isEmpty()) {
            throw new AssertionError("the client opened no socket");
        }
        useSocket(page.sockets.get(page.sockets.size() - 1));
        historyBase = tab.entries.size();
        historyIndexBase = tab.index;
    }

    ClientStorage storeOf(String scope) {
        return switch (scope) {
            case "session" -> tab.sessionStore;
            case "persistent" -> tab.persistentStore;
            case "persistent-secure" -> tab.persistentStore.secure();
            default -> throw new IllegalArgumentException("no storage scope " + scope);
        };
    }

    private void useSocket(FakeBrowser.FakeSocket next) {
        socket = next;
        seen = 0;
        hostKey = null;
    }

    /**
     * The next message the client sent, as the host reads it — its {@code storage} deciphered —, without the
     * keep-alives: a message left with nothing but its {@code requestId} is skipped. {@code null} when none came.
     */
    Map<String, Object> nextSent() {
        for (int waited = 0; waited <= 100; waited += 10) {
            page.advance(waited == 0 ? 0 : 10);
            while (seen < socket.sent.size()) {
                var message = withoutKeepAlives(JsonParser.parseObject(socket.sent.get(seen++)));
                if (message != null) {
                    return storagePlain(message);
                }
            }
        }
        return null;
    }

    /** What the client sent and the host has not read, without the keep-alives, after {@code ms} go by. */
    List<Map<String, Object>> sentWithin(long ms) {
        page.advance(ms);
        var messages = new ArrayList<Map<String, Object>>();
        while (seen < socket.sent.size()) {
            var message = withoutKeepAlives(JsonParser.parseObject(socket.sent.get(seen++)));
            if (message != null) {
                messages.add(message);
            }
        }
        return messages;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> withoutKeepAlives(Map<String, Object> parsed) {
        var message = new LinkedHashMap<>(parsed);
        if (message.get("event") instanceof List<?> events) {
            var kept = new ArrayList<Object>(events);
            kept.removeIf(KEEP_ALIVE::equals);
            if (kept.isEmpty()) {
                message.remove("event");
            } else {
                message.put("event", kept);
            }
        }
        return message.keySet().stream().allMatch("requestId"::equals) ? null : (Map<String, Object>) message;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> storagePlain(Map<String, Object> message) {
        if (message.get("storage") instanceof Map<?, ?> storage) {
            for (var entries : ((Map<String, Object>) storage).values()) {
                for (var entry : ((Map<String, Object>) entries).entrySet()) {
                    entry.setValue(TestCrypto.decipher(requireHostKey(), (String) entry.getValue()));
                }
            }
        }
        return message;
    }

    private SecretKeySpec requireHostKey() {
        if (hostKey == null) {
            throw new AssertionError("storage on a socket whose handshake was not answered");
        }
        return hostKey;
    }

    /**
     * The host's message arrives. {@code "$serverKey"} is a new host key, from which the host derives the connection
     * key with the client's handshake on this socket; the {@code storage} values are ciphered with that key.
     */
    @SuppressWarnings("unchecked")
    void receive(Map<String, Object> message) {
        message = new LinkedHashMap<>(message);
        if ("$serverKey".equals(message.get("serverKey"))) {
            KeyPair server = TestCrypto.newKeyPair();
            message.put("serverKey", TestCrypto.publicKey(server));
            try {
                hostKey = TestCrypto.deriveKey(server.getPrivate(), clientKey(), client.id);
            } catch (GeneralSecurityException e) {
                throw new AssertionError("the client's key is not a P-256 public key", e);
            }
        }
        if (message.get("storage") instanceof Map<?, ?> storage) {
            var ciphered = new LinkedHashMap<String, Object>();
            for (var scope : ((Map<String, Object>) storage).entrySet()) {
                var entries = new LinkedHashMap<String, Object>();
                for (var entry : ((Map<String, Object>) scope.getValue()).entrySet()) {
                    // a value that is not a text goes as it is: a removal, or what the client must take as one
                    entries.put(entry.getKey(), entry.getValue() instanceof String text
                            ? TestCrypto.cipher(requireHostKey(), text)
                            : entry.getValue());
                }
                ciphered.put(scope.getKey(), entries);
            }
            message.put("storage", ciphered);
        }
        socket.listener.onMessage(JsonParser.stringify(message));
        page.runUntilIdle();
    }

    /** The client's key in its handshake on this socket. */
    private String clientKey() {
        for (var text : socket.sent) {
            if (JsonParser.parseObject(text).get("clientKey") instanceof String key) {
                return key;
            }
        }
        throw new AssertionError("no handshake on this socket");
    }

    void closeSocket(int code) {
        socket.readyState = 3;
        socket.listener.onClose(code);
        page.runUntilIdle();
    }

    void socketError() {
        socket.listener.onError();
        page.runUntilIdle();
    }

    /** Waits, up to 30 s of the page's time, for the client to open a new socket; the steps after are about it. */
    /** No new socket for longer than the first wait before a reconnection. */
    void expectNoReconnect() {
        int before = page.sockets.size();
        for (int waited = 0; waited < 3_000; waited += 100) {
            page.advance(100);
        }
        if (page.sockets.size() != before) {
            throw new AssertionError("the client connected again");
        }
    }

    void awaitReconnect() {
        int before = page.sockets.size();
        for (int waited = 0; waited < 30_000 && page.sockets.size() == before; waited += 100) {
            page.advance(100);
        }
        if (page.sockets.size() == before) {
            throw new AssertionError("the client did not connect again");
        }
        useSocket(page.sockets.get(page.sockets.size() - 1));
        page.runUntilIdle();
    }

    void back() {
        var from = tab.hash();
        page.back();
        page.runUntilIdle();
        if (tab.hash().equals(from)) {
            throw new AssertionError("the browser did not go back");
        }
    }

    /** The page's address: its hash, without {@code #}. */
    String address() {
        var hash = tab.hash();
        return hash.startsWith("#") ? hash.substring(1) : hash;
    }

    /** The entries the history has more than when the page started. */
    int entriesAdded() {
        return tab.entries.size() - historyBase;
    }

    /** Where the tab is in the history, from the entry it was at when the page started. */
    int historyAt() {
        return tab.index - historyIndexBase;
    }

    Map<String, Object> scopeOf(String vsid) {
        var scope = client.getViewScope(vsid);
        return scope != null ? scope.getValues() : null;
    }
}
