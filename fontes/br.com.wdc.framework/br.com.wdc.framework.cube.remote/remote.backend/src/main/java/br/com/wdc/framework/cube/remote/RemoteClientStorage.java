package br.com.wdc.framework.cube.remote;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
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
 * <p>
 * The client sends the same map, with every value it holds, in the first message of each connection. A new session
 * is populated from it ({@link #loadFromBootstrap}); a session that already exists compares it with its own copy
 * ({@link #reconcile}): a change written to a connection that was going away reaches the client on the next one.
 * <p>
 * Keys starting with {@value #SECURE_KEY_PREFIX} are reserved: the browser clients keep their secure scope under that
 * prefix, next to the plain values, so the plain scopes refuse them.
 */
public class RemoteClientStorage {

    // :: Scope constants (protocol field names)

    public static final String SCOPE_SESSION           = "session";
    public static final String SCOPE_PERSISTENT        = "persistent";
    public static final String SCOPE_PERSISTENT_SECURE = "persistent-secure";

    /** The prefix the plain scopes refuse: the browser clients keep their secure values under it. */
    public static final String SECURE_KEY_PREFIX = "sec.";

    // :: State

    private final Map<String, String> sessionData    = new ConcurrentHashMap<>();
    private final Map<String, String> persistentData = new ConcurrentHashMap<>();
    /** The keys of {@link #persistentData} the client keeps in its secure scope. */
    private final Set<String> secureKeys = ConcurrentHashMap.newKeySet();
    /**
     * Whether this copy started from what the client holds: {@code false} for a session made from a message that was
     * not its connection's bootstrap, which carries no storage.
     */
    private volatile boolean known = true;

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
        decipherScope(storageMap.get(SCOPE_SESSION), false).forEach((key, value) -> {
            if (value != null) {
                sessionData.put(key, value);
            }
        });
        decipherScope(storageMap.get(SCOPE_PERSISTENT), false).forEach((key, value) -> {
            if (value != null) {
                persistentData.put(key, value);
            }
        });
        decipherScope(storageMap.get(SCOPE_PERSISTENT_SECURE), true).forEach((key, value) -> {
            if (value != null) {
                persistentData.put(key, value);
                secureKeys.add(key);
            }
        });
    }

    /**
     * The session was made from a message that was not its connection's bootstrap: this copy does not know what the
     * client holds, and the next bootstrap completes it ({@link #reconcile}) instead of removing what it lacks.
     */
    public void markUnknown() {
        this.known = false;
    }

    /**
     * Compares what the client holds, as the first message of a connection carries it (the same map as
     * {@link #loadFromBootstrap}; {@code null} when the client holds nothing), with this session's copy, and records
     * a delta for each difference: a value the client lacks or holds otherwise goes again, a key the client holds and
     * this session does not is removed. A delta already pending stays as it is: it carries this session's copy too.
     * The session's copy does not change.
     * <p>
     * A copy that does not know what the client holds ({@link #markUnknown}) takes, instead, the client's values for
     * the keys it has not written, and removes nothing; from then on it knows.
     */
    public void reconcile(Object rawStorage) {
        var storageMap = rawStorage instanceof Map<?, ?> map ? map : Map.of();
        if (!this.known) {
            adopt(decipherScope(storageMap.get(SCOPE_SESSION), false), sessionData, sessionDeltas, null);
            adopt(decipherScope(storageMap.get(SCOPE_PERSISTENT), false), persistentData, persistentDeltas, null);
            adopt(decipherScope(storageMap.get(SCOPE_PERSISTENT_SECURE), true), persistentData,
                    persistentSecureDeltas, secureKeys);
            this.known = true;
            return;
        }
        var plain = new HashMap<String, String>();
        var secure = new HashMap<String, String>();
        persistentData.forEach((key, value) -> (secureKeys.contains(key) ? secure : plain).put(key, value));
        reconcileScope(decipherScope(storageMap.get(SCOPE_SESSION), false), Map.copyOf(sessionData), sessionDeltas);
        reconcileScope(decipherScope(storageMap.get(SCOPE_PERSISTENT), false), plain, persistentDeltas);
        reconcileScope(decipherScope(storageMap.get(SCOPE_PERSISTENT_SECURE), true), secure, persistentSecureDeltas);
    }

    private static void adopt(Map<String, String> client, Map<String, String> data, Map<String, String> deltas,
            Set<String> secure) {
        client.forEach((key, value) -> {
            if (value != null && !deltas.containsKey(key) && data.putIfAbsent(key, value) == null && secure != null) {
                secure.add(key);
            }
        });
    }

    private static void reconcileScope(Map<String, String> client, Map<String, String> own,
            Map<String, String> deltas) {
        own.forEach((key, value) -> {
            if (!value.equals(client.get(key))) {
                deltas.putIfAbsent(key, value);
            }
        });
        for (var key : client.keySet()) {
            if (!own.containsKey(key)) {
                deltas.putIfAbsent(key, DELTA_REMOVE);
            }
        }
    }

    /**
     * The values of one scope of the client's map, deciphered; a value that does not decipher maps to {@code null}.
     * A plain scope's key with the reserved prefix is left out.
     */
    private Map<String, String> decipherScope(Object rawScope, boolean secure) {
        var result = new HashMap<String, String>();
        if (!(rawScope instanceof Map<?, ?> scope)) {
            return result;
        }
        for (var entry : scope.entrySet()) {
            if (!(entry.getKey() instanceof String key) || (!secure && key.startsWith(SECURE_KEY_PREFIX))) {
                continue;
            }
            String value = null;
            if (entry.getValue() instanceof String ciphered && !ciphered.isBlank()) {
                try {
                    value = security.b64Decipher(ciphered);
                } catch (Exception e) {
                    // malformed or tampered: as if the client held no value for the key
                }
            }
            result.put(key, value);
        }
        return result;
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
        return new ScopedView(sessionData, sessionDeltas, null, null);
    }

    /** PERSISTENT-scoped view (plain backing on the client). */
    public ClientStorage persistent() {
        return new ScopedView(persistentData, persistentDeltas, secureKeys, persistentSecure());
    }

    /** PERSISTENT + SECURE-scoped view (secure backing on the client). */
    public ClientStorage persistentSecure() {
        return new ScopedView(persistentData, persistentSecureDeltas, secureKeys, null);
    }

    // :: Inner implementation

    /** Sentinel stored in delta maps to signal client-side key removal (ConcurrentHashMap forbids null values). */
    private static final String DELTA_REMOVE = "\0";

    private static final class ScopedView implements ClientStorage {

        private final Map<String, String> data;
        private final Map<String, String> deltas;
        /** The keys of {@link #data} kept in the secure scope; {@code null} for the session scope. */
        private final Set<String> secureKeys;
        private final ClientStorage secureVariant; // null → this is the secure view (or the session's), secure() returns this

        ScopedView(Map<String, String> data, Map<String, String> deltas, Set<String> secureKeys,
                ClientStorage secureVariant) {
            this.data          = data;
            this.deltas        = deltas;
            this.secureKeys    = secureKeys;
            this.secureVariant = secureVariant;
        }

        private boolean isSecure() {
            return secureKeys != null && secureVariant == null;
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
            if (value == null) {
                remove(key);
                return;
            }
            if (!isSecure() && key.startsWith(SECURE_KEY_PREFIX)) {
                throw new IllegalArgumentException("A plain scope's key may not start with " + SECURE_KEY_PREFIX
                        + ": " + key);
            }
            data.put(key, value);
            if (secureKeys != null) {
                if (isSecure()) {
                    secureKeys.add(key);
                } else {
                    secureKeys.remove(key);
                }
            }
            deltas.put(key, value);
        }

        @Override
        public void remove(String key) {
            data.remove(key);
            if (secureKeys != null) {
                secureKeys.remove(key);
            }
            deltas.put(key, DELTA_REMOVE); // sentinel = remove signal for client
        }
    }
}
