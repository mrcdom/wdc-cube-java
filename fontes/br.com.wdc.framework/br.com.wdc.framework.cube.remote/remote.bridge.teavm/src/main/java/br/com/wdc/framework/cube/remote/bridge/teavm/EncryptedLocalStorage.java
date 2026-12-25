package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;

import br.com.wdc.framework.cube.remote.bridge.teavm.interop.JsObjectConsumer;
import br.com.wdc.framework.cube.remote.bridge.teavm.interop.JsStringConsumer;

/**
 * AES-GCM encrypted {@link ClientStorage} for the TeaVM remote shell.
 * <p>
 * The AES-256 key is generated with {@code extractable: false} and persisted in
 * the origin's IndexedDB ({@code _sec} database, object store {@code k}, key
 * {@code 0}). Because the key is non-extractable, its raw bytes are never
 * accessible to JavaScript — not even via {@code crypto.subtle.exportKey()}.
 * <p>
 * Values are stored in {@code localStorage} under a {@code sec.} prefix as
 * {@code base64(iv[12] || ciphertext)}. A fresh random IV is generated per
 * write.
 * <p>
 * Usage: call {@link #initialize(Runnable)} once at startup (before
 * {@code app.start()}). After the callback fires the cache is fully populated
 * and all read/write operations are synchronous (cache-backed).
 * <p>
 * Fallback: if IndexedDB is unavailable (some private-browsing modes), or
 * {@code crypto.subtle} is (a non-secure context), the storage works in-memory
 * only — data is not persisted across reloads.
 */
public final class EncryptedLocalStorage implements ClientStorage {

    /** Singleton — shared between {@link ScopeCoordinator} and startup. */
    public static final EncryptedLocalStorage INSTANCE = new EncryptedLocalStorage();

    /**
     * localStorage prefix: {@code "{syncNamespace}sec."}.
     * Set once by {@link #configure(String)} before {@link #initialize(Runnable)}.
     */
    private static String lsPrefix = ClientStorage.SECURE_KEY_PREFIX;

    /**
     * Configures the sync namespace prefix.
     * Must be called before {@link #initialize(Runnable)}.
     *
     * @param syncNamespace namespace prefix for sync (e.g. {@code "~rt:"})
     */
    public static void configure(String syncNamespace) {
        lsPrefix = syncNamespace + ClientStorage.SECURE_KEY_PREFIX;
    }

    private final Map<String, String> cache = new LinkedHashMap<>();

    /** The keys written or removed while the stored values are read: what was asked meanwhile wins over what was stored. */
    private final Set<String> touched = new HashSet<>();

    /** Non-null once {@link #initialize} completes successfully. */
    private JSObject cryptoKey = null;

    /** Whether {@link #initialize} was called, and whether it finished; who asks meanwhile waits for it. */
    private static boolean started;
    private static boolean ready;
    private static final List<Runnable> waiting = new ArrayList<>();

    private EncryptedLocalStorage() {
    }

    // -----------------------------------------------------------------------
    // ClientStorage interface
    // -----------------------------------------------------------------------

    @Override
    public ClientStorage secure() {
        return this;
    }

    @Override
    public String get(String key) {
        return cache.get(key);
    }

    @Override
    public void set(String key, String value) {
        touched.add(key);
        cache.put(key, value);
        if (cryptoKey != null) {
            var k = cryptoKey;
            encryptValue(k, value, encrypted -> {
                // a value set or removed after this one was asked for wins: the writes reach the storage in order
                if (encrypted != null && value.equals(cache.get(key))) {
                    lsSetItem(lsPrefix + key, encrypted);
                }
            });
        }
    }

    @Override
    public void remove(String key) {
        touched.add(key);
        cache.remove(key);
        lsRemoveItem(lsPrefix + key);
    }

    @Override
    public Map<String, String> all() {
        return new LinkedHashMap<>(cache);
    }

    // -----------------------------------------------------------------------
    // Initialization
    // -----------------------------------------------------------------------

    /**
     * Opens (or creates) the IndexedDB AES key, then pre-decrypts all
     * {@code sec.*} localStorage entries into the in-memory cache.
     * Calls {@code onReady} when the cache is fully populated.
     * <p>
     * If IndexedDB is unavailable, {@code onReady} is called immediately and
     * the storage works in-memory only.
     *
     * @param onReady called once initialization is complete
     */
    public static void initialize(Runnable onReady) {
        if (ready) {
            onReady.run();
            return;
        }
        waiting.add(onReady);
        if (started) {
            // called again while it loads: the second caller is called back with the first
            return;
        }
        started = true;
        openOrCreateKey(key -> {
            INSTANCE.cryptoKey = key;
            if (isFailed(key)) {
                // in memory only: what is stored stays, for a page that can read it
                INSTANCE.touched.clear();
                ready();
                return;
            }
            decryptAll(key, () -> {
                INSTANCE.writeTouched();
                ready();
            });
        });
    }

    private static void ready() {
        ready = true;
        var callbacks = new ArrayList<>(waiting);
        waiting.clear();
        for (var callback : callbacks) {
            callback.run();
        }
    }

    /**
     * What was set before the key opened went to the cache only: once it opens, each value still held is written,
     * ciphered, and then the keys asked for during the load are no longer told apart.
     */
    private void writeTouched() {
        for (var key : new ArrayList<>(touched)) {
            var value = cache.get(key);
            if (value != null) {
                set(key, value);
            }
        }
        touched.clear();
    }

    private static void decryptAll(JSObject key, Runnable onReady) {
        int len = lsLength();

        // Collect all sec.* pairs first (avoid re-reading while iterating)
        var pairs = new ArrayList<String[]>();
        for (int i = 0; i < len; i++) {
            String rawKey = lsKey(i);
            if (rawKey == null || !rawKey.startsWith(lsPrefix)) continue;
            String b64 = lsGetItem(rawKey);
            if (b64 != null && !b64.isEmpty()) {
                pairs.add(new String[]{rawKey.substring(lsPrefix.length()), b64});
            }
        }

        if (pairs.isEmpty()) {
            onReady.run();
            return;
        }

        int[] remaining = {pairs.size()};
        for (var pair : pairs) {
            String shortKey = pair[0];
            String b64 = pair[1];
            decryptValue(key, b64, plaintext -> {
                if (!INSTANCE.touched.contains(shortKey)) {
                    if (plaintext != null) {
                        // an empty text is a value too
                        INSTANCE.cache.put(shortKey, plaintext);
                    } else if (b64.equals(lsGetItem(lsPrefix + shortKey))) {
                        // unreadable (another key's, or damaged): taken away, unless it was written again meanwhile
                        lsRemoveItem(lsPrefix + shortKey);
                    }
                }
                remaining[0]--;
                if (remaining[0] == 0) {
                    onReady.run();
                }
            });
        }
    }

    // -----------------------------------------------------------------------
    // IndexedDB — open or create the non-extractable AES key
    // -----------------------------------------------------------------------

    @JSBody(params = {"callback"}, script = """
            if (!crypto.subtle) {
                console.warn('[EncryptedLocalStorage] crypto.subtle unavailable (non-secure context)');
                callback({_idbFailed: true});
                return;
            }
            // Called back once: with the key, or with the sentinel when IndexedDB fails or does not answer in 3 s
            // (blocked by another page, for one); the database is closed then, so it blocks no other page
            var db = null;
            var settled = false;
            var finish = function(result) {
                if (settled) { return; }
                settled = true;
                clearTimeout(timer);
                if (db) { db.close(); }
                callback(result);
            };
            var failed = function(why) {
                console.warn('[EncryptedLocalStorage] ' + why + ': the storage works in memory only');
                finish({_idbFailed: true});
            };
            var timer = setTimeout(function() { failed('IndexedDB did not answer in time'); }, 3000);
            var req;
            try {
                req = indexedDB.open('_sec', 1);
            } catch (e) {
                failed('IndexedDB unavailable');
                return;
            }
            req.onupgradeneeded = function(e) {
                e.target.result.createObjectStore('k');
            };
            req.onblocked = function() { failed('IndexedDB is blocked by another page'); };
            req.onerror = function() { failed('IndexedDB unavailable'); };
            req.onsuccess = function() {
                db = req.result;
                var read = function(then) {
                    var getReq = db.transaction('k', 'readonly').objectStore('k').get(0);
                    getReq.onsuccess = function() { then(getReq.result); };
                    getReq.onerror = function() { failed('the key could not be read'); };
                };
                read(function(stored) {
                    if (stored) {
                        finish(stored);
                        return;
                    }
                    crypto.subtle.generateKey(
                        { name: 'AES-GCM', length: 256 }, false,
                        ['encrypt', 'decrypt']
                    ).then(function(key) {
                        // Another page that found no key either may add its own first: that one stays (the add
                        // fails, and the transaction aborts), and this page reads and uses it
                        var tx = db.transaction('k', 'readwrite');
                        tx.objectStore('k').add(key, 0);
                        tx.oncomplete = function() { finish(key); };
                        tx.onabort = function() {
                            read(function(kept) {
                                if (kept) { finish(kept); } else { failed('the key could not be stored'); }
                            });
                        };
                    }).catch(function(e) {
                        console.error('[EncryptedLocalStorage] generateKey failed:', e);
                        finish({_idbFailed: true});
                    });
                });
            };
            """)
    private static native void openOrCreateKey(JsObjectConsumer callback);

    @JSBody(params = {"key"}, script = "return !!key._idbFailed;")
    private static native boolean isFailed(JSObject key);

    // -----------------------------------------------------------------------
    // AES-GCM encrypt / decrypt
    // -----------------------------------------------------------------------

    /**
     * Encrypts {@code text} with the given CryptoKey and calls back with
     * {@code base64(iv[12] || ciphertext)}, or {@code null} on failure.
     */
    @JSBody(params = {"key", "text", "callback"}, script = """
            if (key._idbFailed) { callback(null); return; }
            var iv = crypto.getRandomValues(new Uint8Array(12));
            var encoded = new TextEncoder().encode(text);
            crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv }, key, encoded)
            .then(function(ct) {
                var combined = new Uint8Array(12 + ct.byteLength);
                combined.set(iv, 0);
                combined.set(new Uint8Array(ct), 12);
                var binary = '';
                for (var i = 0; i < combined.length; i++) {
                    binary += String.fromCodePoint(combined[i]);
                }
                callback(btoa(binary));
            }).catch(function(e) {
                console.error('[EncryptedLocalStorage] encrypt failed:', e);
                callback(null);
            });
            """)
    private static native void encryptValue(JSObject key, String text, JsStringConsumer callback);

    /**
     * Decrypts a {@code base64(iv[12] || ciphertext)} value and calls back with
     * the plaintext, which may be empty, or {@code null} on failure.
     */
    @JSBody(params = {"key", "b64", "callback"}, script = """
            if (key._idbFailed) { callback(null); return; }
            try {
                var binary = atob(b64);
                if (binary.length <= 12) { callback(null); return; }
                var combined = new Uint8Array(binary.length);
                for (var i = 0; i < binary.length; i++) combined[i] = binary.charCodeAt(i);
                var iv = combined.slice(0, 12);
                var ct = combined.slice(12);
                crypto.subtle.decrypt({ name: 'AES-GCM', iv: iv }, key, ct)
                .then(function(pt) {
                    callback(new TextDecoder().decode(new Uint8Array(pt)));
                }).catch(function(e) {
                    console.warn('[EncryptedLocalStorage] decrypt failed (stale key?):', e);
                    callback(null);
                });
            } catch(e) {
                callback(null);
            }
            """)
    private static native void decryptValue(JSObject key, String b64, JsStringConsumer callback);

    // -----------------------------------------------------------------------
    // localStorage JS bindings
    // -----------------------------------------------------------------------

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
