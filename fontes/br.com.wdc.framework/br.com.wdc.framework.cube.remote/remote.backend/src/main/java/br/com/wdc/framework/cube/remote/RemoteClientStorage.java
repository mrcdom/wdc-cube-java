package br.com.wdc.framework.cube.remote;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import br.com.wdc.framework.commons.storage.ClientStorage;

/**
 * Server-side implementation of {@link ClientStorage} for remote (WS) sessions.
 * <p>
 * Keeps two in-memory scopes — SESSION and PERSISTENT — populated from the
 * data the client sends at bootstrap. When the presentation layer writes a
 * value, it is recorded as a pending delta and included in the next WS
 * response envelope, so that the client persists it locally.
 * <p>
 * The protocol uses the {@code "storage"} field with these sub-objects:
 * <pre>
 * {
 *   "storage": {
 *     "session":           { "key": "b64cipher(value)" },
 *     "persistent":        { "key": "b64cipher(value)" },
 *     "persistent-secure": { "key": "b64cipher(value)" }
 *   }
 * }
 * </pre>
 * All values travel ciphered via {@link RemoteDataSecurity#b64Cipher}.
 * The {@code "persistent-secure"} scope tells the client to use a secure backing
 * store (Keychain, FlutterSecureStorage, etc.) to keep the value at rest.
 */
public class RemoteClientStorage {

    // :: Scope constants (protocol field names)

    public static final String SCOPE_SESSION           = "session";
    public static final String SCOPE_PERSISTENT        = "persistent";
    public static final String SCOPE_PERSISTENT_SECURE = "persistent-secure";

    // :: State

    private final Map<String, String> sessionData    = new ConcurrentHashMap<>();
    private final Map<String, String> persistentData = new ConcurrentHashMap<>();

    /** null value in delta map = signal to remove the key on the client side. */
    private final Map<String, String> sessionDeltas           = new ConcurrentHashMap<>();
    private final Map<String, String> persistentDeltas        = new ConcurrentHashMap<>();
    private final Map<String, String> persistentSecureDeltas  = new ConcurrentHashMap<>();

    private RemoteDataSecurity security;

    // :: Initialization

    public void init(RemoteDataSecurity security) {
        this.security = security;
    }

    /**
     * Populates both scopes from the {@code "storage"} field of the bootstrap
     * request. All values are expected to be ciphered with the session key.
     */
    @SuppressWarnings("unchecked")
    public void loadFromBootstrap(Object rawStorage) {
        if (!(rawStorage instanceof Map<?, ?> storageMap)) {
            return;
        }
        loadScope((Map<String, Object>) storageMap.get(SCOPE_SESSION),           sessionData);
        loadScope((Map<String, Object>) storageMap.get(SCOPE_PERSISTENT),        persistentData);
        loadScope((Map<String, Object>) storageMap.get(SCOPE_PERSISTENT_SECURE), persistentData);
    }

    private void loadScope(Map<String, Object> scope, Map<String, String> target) {
        if (scope == null) {
            return;
        }
        for (var entry : scope.entrySet()) {
            var ciphered = entry.getValue();
            if (ciphered instanceof String s && !s.isBlank()) {
                try {
                    target.put(entry.getKey(), security.b64Decipher(s));
                } catch (Exception e) {
                    // skip malformed / tampered values
                }
            }
        }
    }

    /**
     * Takes the pending deltas, by scope, as they were recorded: a value, or the removal of the key (as {@link #wireValue}
     * writes it). A delta recorded again while they are taken stays pending, for the next message.
     * Returns {@code null} if there are no pending deltas.
     */
    public Map<String, Map<String, String>> drainDeltas() {
        if (sessionDeltas.isEmpty() && persistentDeltas.isEmpty() && persistentSecureDeltas.isEmpty()) {
            return null;
        }
        Map<String, Map<String, String>> result = new HashMap<>();
        drainInto(sessionDeltas,          result, SCOPE_SESSION);
        drainInto(persistentDeltas,       result, SCOPE_PERSISTENT);
        drainInto(persistentSecureDeltas, result, SCOPE_PERSISTENT_SECURE);
        return result.isEmpty() ? null : result;
    }

    /** A delta as it travels: the value ciphered, or {@code null} for the removal of the key. */
    public String wireValue(String delta) {
        return DELTA_REMOVE.equals(delta) ? null : security.b64Cipher(delta);
    }

    /**
     * Puts back deltas taken for a message that did not go out, unless the key was recorded again since: the later
     * change wins.
     */
    public void restoreDeltas(Map<String, Map<String, String>> taken) {
        if (taken == null) {
            return;
        }
        restoreInto(taken.get(SCOPE_SESSION), sessionDeltas);
        restoreInto(taken.get(SCOPE_PERSISTENT), persistentDeltas);
        restoreInto(taken.get(SCOPE_PERSISTENT_SECURE), persistentSecureDeltas);
    }

    private static void restoreInto(Map<String, String> taken, Map<String, String> deltas) {
        if (taken != null) {
            taken.forEach(deltas::putIfAbsent);
        }
    }

    private void drainInto(Map<String, String> deltas, Map<String, Map<String, String>> out, String scope) {
        if (deltas.isEmpty()) {
            return;
        }
        var scopeMap = new HashMap<String, String>();
        for (var entry : deltas.entrySet()) {
            // Taken only if unchanged: one recorded meanwhile stays for the next message
            if (deltas.remove(entry.getKey(), entry.getValue())) {
                scopeMap.put(entry.getKey(), entry.getValue());
            }
        }
        if (scopeMap.isEmpty()) {
            return;
        }
        out.put(scope, scopeMap);
    }

    // :: ClientStorage views

    /** SESSION-scoped view (plain backing). */
    public ClientStorage session() {
        return new ScopedView(sessionData, sessionDeltas, null);
    }

    /** PERSISTENT-scoped view (plain backing on the client). */
    public ClientStorage persistent() {
        var secureView = new ScopedView(persistentData, persistentSecureDeltas, null);
        return new ScopedView(persistentData, persistentDeltas, secureView);
    }

    /** PERSISTENT + SECURE-scoped view (secure backing on the client). */
    public ClientStorage persistentSecure() {
        return new ScopedView(persistentData, persistentSecureDeltas, null);
    }

    // :: Inner implementation

    /** Sentinel stored in delta maps to signal client-side key removal (ConcurrentHashMap forbids null values). */
    private static final String DELTA_REMOVE = "\0";

    private static final class ScopedView implements ClientStorage {

        private final Map<String, String> data;
        private final Map<String, String> deltas;
        private final ClientStorage secureVariant; // null → secure() returns this

        ScopedView(Map<String, String> data, Map<String, String> deltas, ClientStorage secureVariant) {
            this.data          = data;
            this.deltas        = deltas;
            this.secureVariant = secureVariant;
        }

        @Override
        public ClientStorage secure() {
            return secureVariant != null ? secureVariant : this;
        }

        @Override
        public String get(String key) {
            return data.get(key);
        }

        @Override
        public void set(String key, String value) {
            if (value != null) {
                data.put(key, value);
                deltas.put(key, value);
            } else {
                data.remove(key);
                deltas.put(key, DELTA_REMOVE);
            }
        }

        @Override
        public void remove(String key) {
            data.remove(key);
            deltas.put(key, DELTA_REMOVE); // sentinel = remove signal for client
        }
    }
}
