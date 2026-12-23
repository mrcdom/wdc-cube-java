import { SecretValue, type BrowserScope, type FormMapType } from "./types"
import {
  CAUTHED,
  CLIENT_ALERT_ID,
  BROWSER_VSID,
  INSECURE_MESSAGE,
  ON_ALERT_OK,
  ON_HISTORY_CHANGE,
  ON_KEEP_ALIVE,
  ON_START,
  OUTDATED_MESSAGE,
  TAKEN_OVER_MESSAGE,
} from "./constants"
import type { ChannelCrypto } from "./ChannelCrypto"
import { PATCH, ViewBinding } from "./ViewBinding"
import { DataSecurity } from "./DataSecurity"
import { FlushRequestContext } from "./FlushRequestContext"
import { ReconnectController } from "./ReconnectController"
import { ViewGarbageCollector } from "./ViewGarbageCollector"
import {
  ClientStorage,
  LocalStorageClientStorage,
  SECURE_KEY_PREFIX,
  SessionStorageClientStorage,
} from "./ClientStorage"
import { EncryptedLocalStorage } from "./EncryptedLocalStorage"

export type BridgeOptions = {
  /** The alert shown when the host refuses this bridge's protocol version; its OK reloads the page. */
  outdatedMessage?: string
  /**
   * The alert shown when the session was opened in another tab or window, which took its connection over (close
   * 4004); its OK reloads the page.
   */
  takenOverMessage?: string
  /**
   * The alert shown when the page can't secure its session: the channel cryptography could not make its key (no Web
   * Crypto, and a `channelCrypto` that needs it); its OK reloads the page.
   */
  insecureMessage?: string
  /** The channel cryptography; by default Web Crypto when the context has it, otherwise a pure JS one. */
  channelCrypto?: ChannelCrypto
}

/** How long a tab waits, at most, before asking the host for a session id again. */
const SESSION_ID_RETRY_MAX_MS = 30_000
/** How long one request for a session id may take before it is tried again. */
const SESSION_ID_TIMEOUT_MS = 10_000

/** Why a page stopped: the host refused its version, another tab took its session over, or it can't be secured. */
export type StopReason = "outdated" | "replaced" | "insecure"

/**
 * The client side of one remote application: the session id, the WebSocket exchange (through its
 * `FlushRequestContext`), the history and the scopes the host publishes, by vsid. It knows no UI technology: a view
 * draws the scope it reads with `viewBinding`, and sets the scope's `forceUpdate` to be drawn again (`ReactViews` does it
 * for React).
 */
export class ScopeCoordinator {
  /** The session id: the tab's, kept in its session storage; empty until the host gives a tab with none its own. */
  id: string

  /** Session-scoped storage: in-memory, lives while the tab is open. */
  readonly sessionStore: ClientStorage
  /** Persistent-scoped storage: backed by localStorage, survives page reload. */
  readonly persistentStore: ClientStorage

  readonly viewMap = new Map<string, ViewBinding>()

  formMap: FormMapType = {}

  isConnected = false
  path = ""
  baseWebSocketUtl = ""
  private popStateHandler: ((event: PopStateEvent) => void) | null = null
  /**
   * Whether the next address the host gives is the page's first: it takes the place of the browser's entry (the address
   * the page was opened at) instead of adding one.
   */
  firstAddressDue = true

  readonly dataSecurity: DataSecurity
  readonly contextExchanger: FlushRequestContext
  readonly reconnectController: ReconnectController
  readonly viewGarbageCollector: ViewGarbageCollector
  private readonly outdatedMessage: string
  private readonly takenOverMessage: string
  private readonly insecureMessage: string
  private readonly storagesReady: Promise<void>
  private readonly idReady: Promise<void>
  /** Counts each start and stop: a start that resumes after a stop (or a later start) does nothing. */
  private runs = 0

  constructor(syncNamespace: string, options: BridgeOptions = {}) {
    this.dataSecurity = new DataSecurity(options.channelCrypto)
    this.outdatedMessage = options.outdatedMessage ?? OUTDATED_MESSAGE
    this.takenOverMessage = options.takenOverMessage ?? TAKEN_OVER_MESSAGE
    this.insecureMessage = options.insecureMessage ?? INSECURE_MESSAGE

    this.viewMap.set(BROWSER_VSID, new ViewBinding(BROWSER_VSID))

    // syncNamespace (e.g. '~rr:') qualifies keys for WebSocket sync and isolates
    // the shell's data from other shells on the same origin.
    // .secure uses AES-GCM encryption via IndexedDB (shared across shells).
    const encryptedStorage = new EncryptedLocalStorage(syncNamespace)
    const encryptedSession = new EncryptedLocalStorage(syncNamespace, sessionStorage)
    this.sessionStore = new SessionStorageClientStorage(syncNamespace, () => encryptedSession)
    this.persistentStore = new LocalStorageClientStorage(syncNamespace, () => encryptedStorage)

    // The tab's session id survives F5; a tab with none asks the host for its own
    const stored = sessionStorage.getItem("app_id")
    this.id = stored ?? ""
    this.idReady = stored ? Promise.resolve() : this.newSessionId()

    this.storagesReady = Promise.all([encryptedStorage.initialize(), encryptedSession.initialize()]).then(
      () => undefined,
      CAUTHED,
    )

    const contextPath = location.pathname.split("/")[1]

    this.baseWebSocketUtl =
      (document.location.protocol === "http:" ? "ws://" : "wss://") +
      document.location.host +
      "/" +
      (contextPath ?? "unknown")

    const slashPos = this.baseWebSocketUtl.indexOf("/", 10)
    if (slashPos != -1) {
      this.baseWebSocketUtl = this.baseWebSocketUtl.substring(0, slashPos)
    }

    this.contextExchanger = new FlushRequestContext(this)
    this.reconnectController = new ReconnectController(this)
    this.viewGarbageCollector = new ViewGarbageCollector(this)
  }

  /**
   * Asks the host for a session id (`/api/session/init`), each answer another: two pages that load at the same
   * instant never share one. A host that does not answer (unreachable, full, or silent past
   * `SESSION_ID_TIMEOUT_MS`) is asked again, waiting longer each time; each failed try is told in the console.
   */
  private async newSessionId(): Promise<void> {
    for (let wait = 1000; ; wait = Math.min(wait * 2, SESSION_ID_RETRY_MAX_MS)) {
      const timeout = new AbortController()
      const timer = setTimeout(() => timeout.abort(), SESSION_ID_TIMEOUT_MS)
      try {
        const answer = await fetch("/api/session/init", { cache: "no-store", signal: timeout.signal })
        if (answer.ok) {
          const { appId } = (await answer.json()) as { appId?: unknown }
          if (typeof appId === "string" && appId) {
            this.id = appId
            sessionStorage.setItem("app_id", appId)
            return
          }
          console.warn("[session] the host answered no session id")
        } else {
          console.warn(`[session] no session id from the host: HTTP ${answer.status}`)
        }
      } catch (error) {
        console.warn("[session] no session id from the host:", error)
      } finally {
        clearTimeout(timer)
      }
      await new Promise((resolve) => setTimeout(resolve, wait))
    }
  }

  getBaseWebSocketUrl() {
    return this.baseWebSocketUtl
  }

  /** The scope of a vsid, made empty if the host has not published it yet. */
  viewBinding(vsid: string) {
    let viewBinding = this.viewMap.get(vsid)
    if (!viewBinding) {
      viewBinding = new ViewBinding(vsid)
      this.viewMap.set(vsid, viewBinding)
    }
    return viewBinding
  }

  connect() {
    this.reconnectController.checkNow()
  }

  onStart() {
    const run = ++this.runs
    const action = async () => {
      // The secure storages are read before the first message ciphers them, and the connection needs the session id
      await Promise.all([this.storagesReady, this.idReady])
      if (run !== this.runs) {
        return // stopped (or started again) meanwhile
      }

      // Listen for browser back/forward using raw popstate
      // (pushState/replaceState do NOT fire popstate — no loop)
      if (this.popStateHandler) {
        globalThis.removeEventListener("popstate", this.popStateHandler)
      }
      this.popStateHandler = () => {
        const hash = globalThis.location.hash
        const newPath = hash && hash.length > 1 ? hash.substring(1) : "/"
        if (this.path !== newPath) {
          this.onHistoryChange(newPath)
        }
      }
      globalThis.addEventListener("popstate", this.popStateHandler)

      // the page's address goes in the handshake (`path`) and in its start (`p.path`)
      const hash = globalThis.location.hash
      this.path = hash && hash.length > 1 ? hash.substring(1) : "/"
      this.firstAddressDue = true

      this.setFormField(BROWSER_VSID, "p.path", this.path)
      this.submit(BROWSER_VSID, ON_START)

      this.assureContextExchangerIsConnected()
    }

    action().catch(CAUTHED)
  }

  onStop() {
    this.runs++
    if (this.popStateHandler) {
      globalThis.removeEventListener("popstate", this.popStateHandler)
      this.popStateHandler = null
    }
  }

  /** The browser went Back or Forward: the host is told the entry's address; its answer takes that entry's place. */
  onHistoryChange(path: string) {
    this.setFormField(BROWSER_VSID, "p.path", path)
    this.submit(BROWSER_VSID, ON_HISTORY_CHANGE)
    this.contextExchanger.historyRequested()
  }

  /** The browser view's keep-alive: a request of its own, which the host answers. */
  onKeepAlive() {
    this.submit(BROWSER_VSID, ON_KEEP_ALIVE)
  }

  /** Reloads the page (a test stands in for it). */
  reloadPage: () => void = () => globalThis.location.reload()

  /** Applies the scopes the host sent: a patch (`"~": true`) is merged into what the view has, any other replaces it. */
  applyScopes(scopes: { "#": string; "~"?: boolean }[]) {
    for (const scope of scopes) {
      if (!scope?.["#"]) {
        continue
      }
      const vsid = scope["#"]
      this.viewGarbageCollector.sent(vsid)

      const viewBinding = this.viewBinding(vsid)
      if (scope[PATCH] === true) {
        viewBinding.patchValues(scope)
      } else {
        viewBinding.setValues(scope)
      }
    }
  }

  submit(vsid: string, eventId: number) {
    if (this.contextExchanger.outdated) {
      if (vsid === BROWSER_VSID && eventId === ON_ALERT_OK) {
        this.reloadPage()
      }
      return
    }
    const oldFormMap = this.formMap
    this.formMap = {}
    const silent = vsid === BROWSER_VSID
    this.contextExchanger.submit(oldFormMap, vsid, eventId, silent)
  }

  submitSilent(vsid: string, eventId: number) {
    if (this.contextExchanger.outdated) {
      return
    }
    const oldFormMap = this.formMap
    this.formMap = {}
    this.contextExchanger.submit(oldFormMap, vsid, eventId, true)
  }

  /** A value that goes out ciphered with the key of the connection it goes on (a password). */
  setSecretFormField(vsid: string, fieldName: string, fieldValue: string) {
    this.setFormField(vsid, fieldName, new SecretValue(fieldValue))
  }

  setFormField(vsid: string, fieldName: string, fieldValue: unknown) {
    let formData = this.formMap[vsid] as Record<string, unknown>
    if (!formData) {
      formData = {}
      this.formMap[vsid] = formData
    }
    formData[fieldName] = fieldValue
  }

  readonly assureContextExchangerIsConnected = () => {
    if (!this.id) {
      return // the session id is still on its way: the start connects once it comes
    }
    this.contextExchanger.open(this.reconnectController.url)
  }

  /** Whether the page stopped: nothing more goes out, and the browser view's alert says why. */
  get outdated() {
    return this.contextExchanger.outdated
  }

  /**
   * The bridge stopped: the host refused its protocol version, another tab took its session over, or the session
   * can't be secured. The browser view alerts that the page must be reloaded, saying why.
   */
  showOutdated(reason: StopReason) {
    const view = this.viewMap.get(BROWSER_VSID)
    if (!view) {
      return
    }
    const scope = view.getValues() as BrowserScope
    const text =
      reason === "replaced"
        ? this.takenOverMessage
        : reason === "insecure"
          ? this.insecureMessage
          : this.outdatedMessage
    delete scope.error
    scope.submitting = false
    scope.alertMessage = { id: CLIENT_ALERT_ID, args: [text] }
    view.forceUpdate()
  }

  /**
   * What the page keeps, for the first message after a handshake: each scope's entries, ciphered with the connection's
   * key; `null` when nothing is kept.
   */
  async storageForTheHost(): Promise<Record<string, unknown> | null> {
    const result: Record<string, unknown> = {}

    const addScope = async (scopeName: string, storage: ClientStorage) => {
      const entries = storage.all()
      const keys = Object.keys(entries)
      if (keys.length === 0) return
      const scoped: Record<string, string> = {}
      for (const key of keys) {
        scoped[key] = await this.dataSecurity.b64Cipher(entries[key])
      }
      result[scopeName] = scoped
    }

    await addScope("session", this.sessionStore)
    await addScope("persistent", this.persistentStore)
    await addScope("persistent-secure", this.persistentStore.secure)

    return Object.keys(result).length > 0 ? result : null
  }

  /**
   * Applies a storage delta received from the server.
   * Values are deciphered; a `null`/empty value means removal. A value that does not
   * authenticate is refused (the key keeps what it had).
   */
  async applyStorageDelta(delta: Record<string, unknown>): Promise<void> {
    await this.storeDeciphered(this.decipherStorageDelta(delta))
  }

  /**
   * Starts deciphering a storage delta received from the server, with the key of the connection it came on: each
   * entry, with the value deciphered or `null` (removal). The key is taken now, so a connection that opens before the
   * entries are stored does not change it.
   */
  decipherStorageDelta(delta: Record<string, unknown>): DecipheredStorageEntry[] {
    const entries: DecipheredStorageEntry[] = []
    const addScope = (scope: Record<string, string> | undefined, storage: ClientStorage, secure = false) => {
      if (!scope) return
      for (const [key, ciphered] of Object.entries(scope)) {
        if (!secure && key.startsWith(SECURE_KEY_PREFIX)) {
          // the secure scope's values are kept under that prefix, next to the plain ones: refused in a plain scope
          console.warn(`[storage] a plain scope's key may not start with ${SECURE_KEY_PREFIX}: ${key}`)
          continue
        }
        entries.push({
          storage,
          key,
          value: ciphered
            ? this.dataSecurity.b64Decipher(ciphered).then(
                (text) => ({ text }),
                (error: unknown) => ({ error }),
              )
            : null,
        })
      }
    }

    addScope(delta["session"] as Record<string, string>, this.sessionStore)
    addScope(delta["persistent"] as Record<string, string>, this.persistentStore)
    addScope(delta["persistent-secure"] as Record<string, string>, this.persistentStore.secure, true)
    return entries
  }

  /**
   * Stores the entries of a deciphered storage delta, in order: a `null` value removes the key, one that does not
   * authenticate is refused (the key keeps what it had).
   */
  async storeDeciphered(entries: DecipheredStorageEntry[]): Promise<void> {
    for (const { storage, key, value } of entries) {
      if (!value) {
        storage.remove(key)
        continue
      }
      const deciphered = await value
      if ("text" in deciphered) {
        storage.set(key, deciphered.text)
      } else {
        CAUTHED(deciphered.error)
      }
    }
  }
}

/** An entry of a storage delta the server sent: its value being deciphered, or `null` for its removal. */
export type DecipheredStorageEntry = {
  storage: ClientStorage
  key: string
  value: Promise<{ text: string } | { error: unknown }> | null
}
