/**
 * AES-GCM encrypted localStorage implementation.
 *
 * The AES-256 key is created with `extractable: false` and persisted in the
 * origin's IndexedDB (`_sec` database, object store `k`). Because the key is
 * non-extractable, its raw bytes are never accessible to JavaScript — not even
 * via `crypto.subtle.exportKey()` — which limits the impact of an XSS attack.
 *
 * Values are stored in `localStorage` under a `sec.` prefix as
 * `base64(iv[12] || ciphertext)`. A fresh random IV is generated per write.
 *
 * ### Lifecycle
 * 1. Call `EncryptedLocalStorage.initialize()` once before the app starts.
 * 2. It opens (or creates) the IndexedDB key, then decrypts all existing
 *    `sec.*` entries into an in-memory cache.
 * 3. After the returned Promise resolves, `get`/`set`/`remove` are synchronous
 *    (cache-backed). Each write reaches the Web Storage in order, once it is ciphered.
 *
 * ### Fallback
 * If IndexedDB or Web Crypto is unavailable (some private-browsing modes; a
 * page served over plain HTTP, which is not a secure context), the storage
 * works in-memory only — data is not persisted across reloads.
 */

import { ClientStorage, SECURE_KEY_PREFIX } from "./ClientStorage"
import { CAUTHED } from "./constants"

const IDB_NAME = "_sec"
const IDB_STORE = "k"
const IDB_KEY = 0

export class EncryptedLocalStorage implements ClientStorage {
  private readonly cache = new Map<string, string>()
  private cryptoKey: CryptoKey | null = null
  private readonly lsPrefix: string
  private readonly storage: Storage
  /** The writes to the Web Storage, one after another: each reaches it in the order it was asked. */
  private writes: Promise<void> = Promise.resolve()
  /** The keys written or removed while the stored values are read: what was asked meanwhile wins over what was stored. */
  private readonly touched = new Set<string>()

  /**
   * @param storageNamespace the prefix of the keys this page keeps, apart from another page's on the same origin;
   *                      convention: `'~<shellId>:'` (e.g. `'~rr:'`).
   *                      Prepended to every stored key and stripped in `all()`.
   *                      Also used to derive the storage prefix: `'<storageNamespace>sec.'`.
   * @param storage       backing Web Storage (`localStorage` or `sessionStorage`).
   *                      Defaults to `localStorage`.
   */
  constructor(
    private readonly storageNamespace = "",
    storage?: Storage,
  ) {
    this.lsPrefix = `${storageNamespace}${SECURE_KEY_PREFIX}`
    this.storage = storage ?? localStorage
  }

  get secure(): ClientStorage {
    return this
  }

  get(key: string): string | null {
    return this.cache.get(key) ?? null
  }

  set(key: string, value: string): void {
    this.touched.add(key)
    this.cache.set(key, value)
    const cryptoKey = this.cryptoKey
    if (!cryptoKey) return
    this.writes = this.writes
      .then(async () => {
        const stored = await encryptValue(cryptoKey, value)
        // a later write of the same key may have come meanwhile: the last one wins
        if (this.cache.get(key) === value) this.storage.setItem(this.lsPrefix + key, stored)
      })
      .catch(CAUTHED)
  }

  remove(key: string): void {
    this.touched.add(key)
    this.cache.delete(key)
    this.writes = this.writes.then(() => this.storage.removeItem(this.lsPrefix + key)).catch(CAUTHED)
  }

  all(): Record<string, string> {
    const result: Record<string, string> = {}
    for (const [k, v] of this.cache) {
      result[k] = v
    }
    return result
  }

  /**
   * Initialises the AES-GCM key from IndexedDB and pre-decrypts all stored
   * `sec.*` entries into the in-memory cache. Must be awaited before the app
   * starts so that `get()` returns correct values synchronously.
   */
  async initialize(): Promise<void> {
    try {
      this.cryptoKey = await sharedKey()
    } catch {
      // IndexedDB unavailable — in-memory only
      return
    }

    if (!this.cryptoKey) return

    const key = this.cryptoKey
    const len = this.storage.length
    const entries: Array<{ short: string; b64: string }> = []
    for (let i = 0; i < len; i++) {
      const rawKey = this.storage.key(i)
      if (rawKey && rawKey.startsWith(this.lsPrefix)) {
        const b64 = this.storage.getItem(rawKey)
        if (b64) entries.push({ short: rawKey.slice(this.lsPrefix.length), b64 })
      }
    }

    await Promise.all(
      entries.map(async ({ short, b64 }) => {
        const plaintext = await decryptValue(key, b64)
        if (this.touched.has(short)) return
        if (plaintext === null) {
          // another key's, or damaged: it can never be read, so it goes
          if (this.storage.getItem(this.lsPrefix + short) === b64) this.storage.removeItem(this.lsPrefix + short)
        } else {
          this.cache.set(short, plaintext)
        }
      }),
    )
    // what was set before the key opened went to the cache only: each value still held is written now
    for (const short of [...this.touched]) {
      const value = this.cache.get(short)
      if (value !== undefined) this.set(short, value)
    }
    this.touched.clear()
  }
}

// ---------------------------------------------------------------------------
// IndexedDB helpers
// ---------------------------------------------------------------------------

/**
 * The origin's AES key, opened once for every instance: the local and session storages initialize together, and two
 * concurrent opens on an empty database would each generate a key — the values encrypted with the one that was not
 * kept could never be read again.
 */
let keyPromise: Promise<CryptoKey> | null = null

function sharedKey(): Promise<CryptoKey> {
  keyPromise ??= openOrCreateKey().catch((error) => {
    keyPromise = null
    throw error
  })
  return keyPromise
}

/** How long the key may take to come from IndexedDB before the storage works in memory only. */
const KEY_TIMEOUT_MS = 3000

/**
 * Opens (or creates) the `_sec` IndexedDB and returns the stored AES key, generating and persisting a new one if none
 * exists yet. Two pages that both find none each generate one, and only the first to add it keeps it: the other reads
 * the key that stayed, so the values either page encrypts can be read by both. An IndexedDB that does not answer in
 * {@link KEY_TIMEOUT_MS} (blocked by another page, for one) rejects, and the storage works in memory only.
 */
function openOrCreateKey(): Promise<CryptoKey> {
  if (typeof crypto === "undefined" || !crypto.subtle) {
    return Promise.reject(new Error("Web Crypto is not available (not a secure context)"))
  }
  if (typeof indexedDB === "undefined") {
    return Promise.reject(new Error("IndexedDB is not available"))
  }
  return new Promise<CryptoKey>((resolve, reject) => {
    let db: IDBDatabase | null = null
    // the key is read once: the database is closed, so it blocks no other page
    const close = () => db?.close()
    const timer = setTimeout(() => {
      close()
      reject(new Error("IndexedDB did not answer in time"))
    }, KEY_TIMEOUT_MS)
    const done = (key: CryptoKey) => {
      clearTimeout(timer)
      close()
      resolve(key)
    }
    const fail = (error: unknown) => {
      clearTimeout(timer)
      close()
      reject(error)
    }

    const req = indexedDB.open(IDB_NAME, 1)
    req.onupgradeneeded = (e) => {
      ;(e.target as IDBOpenDBRequest).result.createObjectStore(IDB_STORE)
    }
    req.onblocked = () => fail(new Error("IndexedDB is blocked by another page"))
    req.onerror = () => fail(req.error)
    req.onsuccess = () => {
      const opened = req.result
      db = opened
      const read = (then: (key: CryptoKey | undefined) => void) => {
        const get = opened.transaction(IDB_STORE, "readonly").objectStore(IDB_STORE).get(IDB_KEY)
        get.onsuccess = () => then(get.result as CryptoKey | undefined)
        get.onerror = () => fail(get.error)
      }
      read((stored) => {
        if (stored) {
          done(stored)
          return
        }
        crypto.subtle
          .generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"])
          .then((key) => {
            const tx = opened.transaction(IDB_STORE, "readwrite")
            tx.objectStore(IDB_STORE).add(key, IDB_KEY)
            tx.oncomplete = () => done(key)
            // another page added its key first (the add fails, and the transaction aborts): that one stays, and this
            // page uses it
            tx.onabort = () =>
              read((kept) => (kept ? done(kept) : fail(tx.error ?? new Error("The key was not stored"))))
          })
          .catch(fail)
      })
    }
  })
}

// ---------------------------------------------------------------------------
// Crypto helpers
// ---------------------------------------------------------------------------

/** Encrypts `text` and returns `base64(iv[12] || ciphertext)`. */
async function encryptValue(key: CryptoKey, text: string): Promise<string> {
  const iv = crypto.getRandomValues(new Uint8Array(12))
  const encoded = new TextEncoder().encode(text)
  const ct = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, encoded)
  const combined = new Uint8Array(12 + ct.byteLength)
  combined.set(iv, 0)
  combined.set(new Uint8Array(ct), 12)
  let s = ""
  for (let i = 0; i < combined.length; i++) s += String.fromCharCode(combined[i])
  return btoa(s)
}

/** Decrypts a `base64(iv[12] || ciphertext)` value. Returns `null` on failure. */
async function decryptValue(key: CryptoKey, b64: string): Promise<string | null> {
  try {
    const s = atob(b64)
    const b = new Uint8Array(s.length)
    for (let i = 0; i < s.length; i++) b[i] = s.charCodeAt(i)
    const pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: b.slice(0, 12) }, key, b.slice(12))
    return new TextDecoder().decode(new Uint8Array(pt))
  } catch {
    return null
  }
}
