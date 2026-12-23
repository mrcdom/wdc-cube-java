package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.teavm.jso.JSBody;

import br.com.wdc.framework.cube.remote.bridge.teavm.interop.Console;

/**
 * Client-side key-value storage abstraction.
 * <p>
 * Mirrors the Java/Dart/TypeScript {@code ClientStorage} design: two scopes
 * (session and persistent) with a {@link #secure()} view for sensitive values.
 * <p>
 * All values that travel over WebSocket are ciphered regardless of the scope.
 * The {@code .secure()} view is a hint to use a more secure backing store.
 * In the browser there is no Keychain, so secure storage uses {@code localStorage}
 * with a {@code sec.} key prefix to namespace it away from plain persistent values.
 */
public interface ClientStorage {

    /**
     * Prefix, inside a shell's sync namespace, of the keys of the {@code secure()} view ({@link EncryptedLocalStorage}).
     * The plain views leave them out of {@code all()}: they are ciphertext of the secure scope, not values of their own.
     */
    String SECURE_KEY_PREFIX = "sec.";

    /**
     * The keys the bridge itself keeps in {@code sessionStorage}, outside any namespace: the tab's session id and the
     * mark of a reload for a refused session. They are not the app's: the session scope neither sends them to the host
     * nor lets the host write them, whatever its namespace (an empty one included).
     */
    Set<String> BRIDGE_SESSION_KEYS = Set.of("app_id", "app_reloaded_for_session");

    /**
     * The prefix of the keys the bridge itself keeps in {@code localStorage} (the last address visited, which a native
     * shell restores). They are not the app's: the persistent scope neither sends them to the host nor lets the host
     * write them, whatever its namespace (an empty one included).
     */
    String BRIDGE_LOCAL_PREFIX = "wdc-bridge:";


    /** Returns a view that uses secure backing (or {@code this} if already secure). */
    ClientStorage secure();

    String get(String key);

    void set(String key, String value);

    void remove(String key);

    /** All entries in this scope. Used when building the WebSocket bootstrap payload. */
    Map<String, String> all();

    // ---------------------------------------------------------------------------
    // In-memory fallback (use only outside the browser)
    // ---------------------------------------------------------------------------

    class InMemoryClientStorage implements ClientStorage {
        private final Map<String, String> data = new LinkedHashMap<>();

        @Override public ClientStorage secure() { return this; }
        @Override public String get(String key) { return data.get(key); }
        @Override public void set(String key, String value) { data.put(key, value); }
        @Override public void remove(String key) { data.remove(key); }
        @Override public Map<String, String> all() { return new LinkedHashMap<>(data); }
    }

    // ---------------------------------------------------------------------------
    // sessionStorage-backed (session scope — survives F5, not tab close)
    // ---------------------------------------------------------------------------

    class SessionStorageClientStorage implements ClientStorage {

        private final String syncNamespace;
        private ClientStorage _secure;
        private final Supplier<ClientStorage> secureFactory;

        /**
         * @param syncNamespace namespace prefix for sync (e.g. {@code "~rt:"})
         * @param secureFactory factory for the {@link #secure()} view; pass {@code null}
         *                      to fall back to {@code this} (no encryption)
         */
        public SessionStorageClientStorage(String syncNamespace, Supplier<ClientStorage> secureFactory) {
            this.syncNamespace = syncNamespace;
            this.secureFactory = secureFactory;
        }

        @Override
        public ClientStorage secure() {
            if (secureFactory == null) return this;
            if (_secure == null) _secure = secureFactory.get();
            return _secure;
        }

        @Override
        public String get(String key) { return ssGetItem(syncNamespace + key); }

        @Override
        public void set(String key, String value) {
            if (!isBridgeKey(key)) ssSetItem(syncNamespace + key, value);
        }

        @Override
        public void remove(String key) {
            if (!isBridgeKey(key)) ssRemoveItem(syncNamespace + key);
        }

        private boolean isBridgeKey(String key) {
            if (!BRIDGE_SESSION_KEYS.contains(syncNamespace + key)) return false;
            Console.warn("[storage] the session scope may not write the bridge's own key: " + key);
            return true;
        }

        @Override
        public Map<String, String> all() {
            var result = new LinkedHashMap<String, String>();
            int len = ssLength();
            for (int i = 0; i < len; i++) {
                String rawKey = ssKey(i);
                if (rawKey == null || !rawKey.startsWith(syncNamespace) || BRIDGE_SESSION_KEYS.contains(rawKey)) continue;
                String shortKey = rawKey.substring(syncNamespace.length());
                if (shortKey.startsWith(SECURE_KEY_PREFIX)) continue;
                String v = ssGetItem(rawKey);
                if (v != null) result.put(shortKey, v);
            }
            return result;
        }

        @JSBody(params = {"key"}, script = "try { return sessionStorage.getItem(key); } catch(e) { return null; }")
        private static native String ssGetItem(String key);

        @JSBody(params = {"key", "val"}, script = "try { sessionStorage.setItem(key, val); } catch(e) {}")
        private static native void ssSetItem(String key, String val);

        @JSBody(params = {"key"}, script = "try { sessionStorage.removeItem(key); } catch(e) {}")
        private static native void ssRemoveItem(String key);

        @JSBody(params = {}, script = "try { return sessionStorage.length; } catch(e) { return 0; }")
        private static native int ssLength();

        @JSBody(params = {"i"}, script = "try { return sessionStorage.key(i); } catch(e) { return null; }")
        private static native String ssKey(int i);
    }

    // ---------------------------------------------------------------------------
    // localStorage-backed implementation (persistent scope)
    // ---------------------------------------------------------------------------

    class LocalStorageClientStorage implements ClientStorage {

        private final String syncNamespace;
        private final Supplier<ClientStorage> secureFactory;
        private ClientStorage _secure;

        /**
         * @param syncNamespace namespace prefix that qualifies entries for WebSocket sync
         *                      (e.g. {@code "~rt:"}); prepended to every stored key and
         *                      stripped in {@link #all()}
         * @param secureFactory factory that produces the {@link #secure()} view
         */
        public LocalStorageClientStorage(String syncNamespace, Supplier<ClientStorage> secureFactory) {
            this.syncNamespace = syncNamespace;
            this.secureFactory = secureFactory;
        }

        @Override
        public ClientStorage secure() {
            if (_secure == null) _secure = secureFactory.get();
            return _secure;
        }

        @Override
        public String get(String key) { return lsGetItem(syncNamespace + key); }

        @Override
        public void set(String key, String value) {
            if (!isBridgeKey(key)) lsSetItem(syncNamespace + key, value);
        }

        @Override
        public void remove(String key) {
            if (!isBridgeKey(key)) lsRemoveItem(syncNamespace + key);
        }

        private boolean isBridgeKey(String key) {
            if (!(syncNamespace + key).startsWith(BRIDGE_LOCAL_PREFIX)) return false;
            Console.warn("[storage] the persistent scope may not write the bridge's own key: " + key);
            return true;
        }

        @Override
        public Map<String, String> all() {
            var result = new LinkedHashMap<String, String>();
            int len = lsLength();
            for (int i = 0; i < len; i++) {
                String rawKey = lsKey(i);
                if (rawKey == null || !rawKey.startsWith(syncNamespace) || rawKey.startsWith(BRIDGE_LOCAL_PREFIX)) continue;
                String shortKey = rawKey.substring(syncNamespace.length());
                if (shortKey.startsWith(SECURE_KEY_PREFIX)) continue;
                String v = lsGetItem(rawKey);
                if (v != null) result.put(shortKey, v);
            }
            return result;
        }

        @JSBody(params = {"key"}, script = "try { return localStorage.getItem(key); } catch(e) { return null; }")
        private static native String lsGetItem(String key);

        @JSBody(params = {"key", "val"}, script = "try { localStorage.setItem(key, val); } catch(e) {}")
        private static native void lsSetItem(String key, String val);

        @JSBody(params = {"key"}, script = "try { localStorage.removeItem(key); } catch(e) {}")
        private static native void lsRemoveItem(String key);

        @JSBody(params = {}, script = "try { return localStorage.length; } catch(e) { return 0; }")
        private static native int lsLength();

        @JSBody(params = {"i"}, script = "try { return localStorage.key(i); } catch(e) { return null; }")
        private static native String lsKey(int i);
    }
}
