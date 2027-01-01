/**
 * Client-side key-value storage abstraction.
 *
 * Mirrors the Java/Dart `ClientStorage` design: two scopes (session and
 * persistent) with a `.secure` view for sensitive values.
 *
 * All values that travel over WebSocket are ciphered regardless of the scope.
 * The `.secure` view keeps its values in the most secure store the platform
 * has (e.g., Keychain on mobile).
 *
 * In the browser there is no Keychain, so `.secure` keeps its values in
 * `localStorage` ciphered with AES-GCM (`EncryptedLocalStorage`), under a
 * `sec.` key prefix apart from the plain persistent values.
 */

export interface ClientStorage {
  /** Returns a view that uses secure backing (or `this` if already secure). */
  readonly secure: ClientStorage

  get(key: string): string | null
  set(key: string, value: string): void
  remove(key: string): void

  /** All entries in this scope. Sent to the host in the first message after each handshake. */
  all(): Record<string, string>
}

// ---------------------------------------------------------------------------
// In-memory fallback (use only outside the browser)
// ---------------------------------------------------------------------------

export class InMemoryClientStorage implements ClientStorage {
  private readonly _data = new Map<string, string>()

  get secure(): ClientStorage {
    return this
  }
  get(key: string): string | null {
    return this._data.get(key) ?? null
  }
  set(key: string, value: string): void {
    this._data.set(key, value)
  }
  remove(key: string): void {
    this._data.delete(key)
  }
  all(): Record<string, string> {
    return Object.fromEntries(this._data)
  }
}

/**
 * Prefix, inside a shell's storage namespace, of the keys that belong to the `.secure` view
 * (see `EncryptedLocalStorage`). The plain views leave them out of `all()`: they are ciphertext
 * of the secure scope, not values of their own.
 */
export const SECURE_KEY_PREFIX = "sec."

/** The key, in `sessionStorage` and outside any namespace, of the tab's session id. */
export const SESSION_ID_KEY = "app_id"

/**
 * The key, in `sessionStorage` and outside any namespace, set while the page reloads because the host refused its
 * session (close 4001), until a handshake is answered: a second refusal before that stops the page instead.
 */
export const RELOADED_KEY = "app_reloaded_for_session"

/**
 * The keys the bridge itself keeps in `sessionStorage`, outside any namespace: the tab's session id and the mark of a
 * reload for a refused session. They are not the app's: the session scope neither sends
 * them to the host nor lets the host write them, whatever its namespace (an empty one included).
 */
export const BRIDGE_SESSION_KEYS: ReadonlySet<string> = new Set([SESSION_ID_KEY, RELOADED_KEY])

// ---------------------------------------------------------------------------
// sessionStorage-backed (session scope — survives F5, not tab close)
// ---------------------------------------------------------------------------

/**
 * `sessionStorage`-backed implementation.
 *
 * @param storageNamespace the prefix of the keys this page keeps, apart from another page's on the same origin;
 *                      prepended to every stored key and stripped when building `all()`.
 *                      Convention: `'~<shellId>:'` (e.g. `'~rr:'`).
 * @param secureFactory factory that produces the `.secure` view of this storage.
 *                      Defaults to `this` (no encryption — fallback).
 */
export class SessionStorageClientStorage implements ClientStorage {
  private _secure: ClientStorage | null = null

  constructor(
    private readonly storageNamespace: string = "",
    private readonly secureFactory: (() => ClientStorage) | null = null,
  ) {}

  get secure(): ClientStorage {
    if (this.secureFactory) return (this._secure ??= this.secureFactory())
    return this
  }

  get(key: string): string | null {
    return sessionStorage.getItem(this.storageNamespace + key)
  }

  set(key: string, value: string): void {
    if (this.isBridgeKey(key)) return
    sessionStorage.setItem(this.storageNamespace + key, value)
  }

  remove(key: string): void {
    if (this.isBridgeKey(key)) return
    sessionStorage.removeItem(this.storageNamespace + key)
  }

  /** Whether `key` is one of the bridge's own, which the session scope neither sends nor writes. */
  reserves(key: string): boolean {
    return BRIDGE_SESSION_KEYS.has(this.storageNamespace + key)
  }

  private isBridgeKey(key: string): boolean {
    if (!this.reserves(key)) return false
    console.warn(`Remote bridge: the session scope may not write the bridge's own key: ${key}`)
    return true
  }

  all(): Record<string, string> {
    const result: Record<string, string> = {}
    for (let i = 0; i < sessionStorage.length; i++) {
      const rawKey = sessionStorage.key(i)
      if (rawKey === null || !rawKey.startsWith(this.storageNamespace) || BRIDGE_SESSION_KEYS.has(rawKey)) continue
      const key = rawKey.substring(this.storageNamespace.length)
      if (key.startsWith(SECURE_KEY_PREFIX)) continue
      const v = sessionStorage.getItem(rawKey)
      if (v !== null) result[key] = v
    }
    return result
  }
}

// ---------------------------------------------------------------------------
// localStorage-backed (persistent scope)
// ---------------------------------------------------------------------------

/**
 * `localStorage`-backed implementation.
 *
 * @param storageNamespace the prefix of the keys this page keeps, apart from another page's on the same origin;
 *                      prepended to every stored key and stripped when building `all()`.
 *                      Convention: `'~<shellId>:'` (e.g. `'~rr:'`).
 * @param secureFactory factory that produces the `.secure` view of this storage
 */
export class LocalStorageClientStorage implements ClientStorage {
  private _secure: ClientStorage | null = null

  constructor(
    private readonly storageNamespace: string = "",
    private readonly secureFactory: () => ClientStorage = () => new InMemoryClientStorage(),
  ) {}

  get secure(): ClientStorage {
    return (this._secure ??= this.secureFactory())
  }

  get(key: string): string | null {
    return localStorage.getItem(this.storageNamespace + key)
  }

  set(key: string, value: string): void {
    localStorage.setItem(this.storageNamespace + key, value)
  }

  remove(key: string): void {
    localStorage.removeItem(this.storageNamespace + key)
  }

  all(): Record<string, string> {
    const result: Record<string, string> = {}
    for (let i = 0; i < localStorage.length; i++) {
      const rawKey = localStorage.key(i)
      if (rawKey === null || !rawKey.startsWith(this.storageNamespace)) continue
      const key = rawKey.substring(this.storageNamespace.length)
      if (key.startsWith(SECURE_KEY_PREFIX)) continue
      const v = localStorage.getItem(rawKey)
      if (v !== null) result[key] = v
    }
    return result
  }
}
