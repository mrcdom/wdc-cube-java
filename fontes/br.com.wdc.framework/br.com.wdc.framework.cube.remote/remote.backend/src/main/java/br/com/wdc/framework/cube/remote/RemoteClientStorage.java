package br.com.wdc.framework.cube.remote;

import java.util.HashMap;
import java.util.LinkedHashMap;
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

    public static final String SESSION           = "session";
    public static final String PERSISTENT        = "persistent";
    public static final String PERSISTENT_SECURE = "persistent-secure";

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

    /** The changes the client has not been sent yet, by key: a value, or the key's removal. */
    private final Map<String, Change> sessionDeltas           = new ConcurrentHashMap<>();
    private final Map<String, Change> persistentDeltas        = new ConcurrentHashMap<>();
    private final Map<String, Change> persistentSecureDeltas  = new ConcurrentHashMap<>();

    private RemoteDataSecurity security;

    /** Told of each value set or removed, after it is recorded: the session sends it, as it sends a view changed. */
    private volatile Runnable changed = () -> {
    };

    // :: Initialization

    public void init(RemoteDataSecurity security) {
        this.security = security;
    }

    /** Who is told of each value set or removed through a view, after it is recorded. */
    public void onChange(Runnable changed) {
        this.changed = changed != null ? changed : () -> {
        };
    }

    private void changed() {
        this.changed.run();
    }

    /** Whether a value set or removed waits to go to the client. */
    public boolean hasChanges() {
        return !(sessionDeltas.isEmpty() && persistentDeltas.isEmpty() && persistentSecureDeltas.isEmpty());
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
        decipherScope(storageMap.get(SESSION), false).forEach((key, value) -> {
            if (value != null) {
                sessionData.put(key, value);
            }
        });
        decipherScope(storageMap.get(PERSISTENT), false).forEach((key, value) -> {
            if (value != null) {
                persistentData.put(key, value);
            }
        });
        decipherScope(storageMap.get(PERSISTENT_SECURE), true).forEach((key, value) -> {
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
     * <p>
     * It runs on the connection's thread, beside the session's messages: no message takes the deltas while they are
     * being recorded ({@link #takeChanges}), so the difference goes whole in one message.
     */
    public synchronized void reconcile(Object rawStorage) {
        var storageMap = rawStorage instanceof Map<?, ?> map ? map : Map.of();
        if (!this.known) {
            adopt(decipherScope(storageMap.get(SESSION), false), sessionData, sessionDeltas, null);
            adopt(decipherScope(storageMap.get(PERSISTENT), false), persistentData, persistentDeltas, null);
            adopt(decipherScope(storageMap.get(PERSISTENT_SECURE), true), persistentData,
                    persistentSecureDeltas, secureKeys);
            this.known = true;
            return;
        }
        var plain = new HashMap<String, String>();
        var secure = new HashMap<String, String>();
        persistentData.forEach((key, value) -> (secureKeys.contains(key) ? secure : plain).put(key, value));
        reconcileScope(decipherScope(storageMap.get(SESSION), false), Map.copyOf(sessionData), sessionDeltas);
        reconcileScope(decipherScope(storageMap.get(PERSISTENT), false), plain, persistentDeltas);
        reconcileScope(decipherScope(storageMap.get(PERSISTENT_SECURE), true), secure, persistentSecureDeltas);
    }

    private static void adopt(Map<String, String> client, Map<String, String> data, Map<String, Change> deltas,
            Set<String> secure) {
        client.forEach((key, value) -> {
            if (value != null && !deltas.containsKey(key) && data.putIfAbsent(key, value) == null && secure != null) {
                secure.add(key);
            }
        });
    }

    private static void reconcileScope(Map<String, String> client, Map<String, String> own,
            Map<String, Change> deltas) {
        own.forEach((key, value) -> {
            if (!value.equals(client.get(key))) {
                deltas.putIfAbsent(key, new Change(value));
            }
        });
        for (var key : client.keySet()) {
            if (!own.containsKey(key)) {
                deltas.putIfAbsent(key, Change.REMOVAL);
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
     * Takes the pending deltas, by scope, as they were recorded: a value, or {@code null} for the removal of the key. A delta recorded again while they are taken stays pending, for the next message.
     * Returns {@code null} if there are no pending deltas.
     */
    public synchronized Map<String, Map<String, String>> takeChanges() {
        if (sessionDeltas.isEmpty() && persistentDeltas.isEmpty() && persistentSecureDeltas.isEmpty()) {
            return null;
        }
        // in a fixed order: session, persistent, persistent-secure
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        drainInto(sessionDeltas,          result, SESSION);
        drainInto(persistentDeltas,       result, PERSISTENT);
        drainInto(persistentSecureDeltas, result, PERSISTENT_SECURE);
        return result.isEmpty() ? null : result;
    }

    /** A delta as it travels: the value ciphered, or {@code null} for the removal of the key. */
    public String wireValue(String delta) {
        return delta == null ? null : security.b64Cipher(delta);
    }

    /**
     * Puts back deltas taken for a message that did not go out, unless the key was recorded again since: the later
     * change wins.
     */
    public synchronized void putBack(Map<String, Map<String, String>> taken) {
        if (taken == null) {
            return;
        }
        restoreInto(taken.get(SESSION), sessionDeltas);
        restoreInto(taken.get(PERSISTENT), persistentDeltas);
        restoreInto(taken.get(PERSISTENT_SECURE), persistentSecureDeltas);
    }

    private static void restoreInto(Map<String, String> taken, Map<String, Change> deltas) {
        if (taken != null) {
            taken.forEach((key, value) -> deltas.putIfAbsent(key, value == null ? Change.REMOVAL : new Change(value)));
        }
    }

    private void drainInto(Map<String, Change> deltas, Map<String, Map<String, String>> out, String scope) {
        if (deltas.isEmpty()) {
            return;
        }
        var scopeMap = new HashMap<String, String>();
        for (var entry : deltas.entrySet()) {
            // Taken only if unchanged: one recorded meanwhile stays for the next message
            if (deltas.remove(entry.getKey(), entry.getValue())) {
                scopeMap.put(entry.getKey(), entry.getValue().value);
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
        return new ScopedView(this, sessionData, sessionDeltas, null, null, null);
    }

    /** PERSISTENT-scoped view (plain backing on the client). */
    public ClientStorage persistent() {
        return new ScopedView(this, persistentData, persistentDeltas, secureKeys, persistentSecureDeltas,
                persistentSecure());
    }

    /** PERSISTENT + SECURE-scoped view (secure backing on the client). */
    public ClientStorage persistentSecure() {
        return new ScopedView(this, persistentData, persistentSecureDeltas, secureKeys, persistentDeltas, null);
    }

    // :: Inner implementation

    /**
     * A change not sent yet: a value, or the key's removal ({@code null}). Compared by identity, so that a change
     * recorded again while the deltas are taken, even with the same value, stays for the next message.
     */
    private static final class Change {

        static final Change REMOVAL = new Change(null);

        final String value;

        Change(String value) {
            this.value = value;
        }
    }

    private static final class ScopedView implements ClientStorage {

        private final RemoteClientStorage owner;
        private final Map<String, String> data;
        private final Map<String, Change> deltas;
        /** The keys of {@link #data} kept in the secure scope; {@code null} for the session scope. */
        private final Set<String> secureKeys;
        /** The deltas of the persistent scope's other view (plain or secure); {@code null} for the session scope. */
        private final Map<String, Change> otherDeltas;
        private final ClientStorage secureVariant; // null → this is the secure view (or the session's), secure() returns this

        ScopedView(RemoteClientStorage owner, Map<String, String> data, Map<String, Change> deltas,
                Set<String> secureKeys, Map<String, Change> otherDeltas, ClientStorage secureVariant) {
            this.owner         = owner;
            this.data          = data;
            this.deltas        = deltas;
            this.secureKeys    = secureKeys;
            this.otherDeltas   = otherDeltas;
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
            var held = data.put(key, value) != null;
            if (secureKeys != null) {
                var wasSecure = isSecure() ? !secureKeys.add(key) : secureKeys.remove(key);
                if (held && wasSecure != isSecure()) {
                    // the key moves between the client's plain and secure scopes: the one it leaves loses it
                    otherDeltas.put(key, Change.REMOVAL);
                }
            }
            deltas.put(key, new Change(value));
            owner.changed();
        }

        @Override
        public void remove(String key) {
            var held = data.remove(key) != null;
            if (secureKeys != null) {
                var wasSecure = secureKeys.remove(key);
                if (held && wasSecure != isSecure()) {
                    // held by the other scope of the client: removed there
                    otherDeltas.put(key, Change.REMOVAL);
                    owner.changed();
                    return;
                }
            }
            deltas.put(key, Change.REMOVAL);
            owner.changed();
        }
    }
}
