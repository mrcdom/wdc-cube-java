import React from "react"

import { SecretValue, type BrowserScope, type FormMapType, type IViewFactory } from "./types"
import { CAUTHED, BROWSER_VSID, ON_ALERT_OK, OUTDATED_MESSAGE, REPLACED_MESSAGE } from "./constants"
import type { ChannelCrypto } from "./ChannelCrypto"
import { PATCH, ViewScope } from "./ViewScope"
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
  replacedMessage?: string
  /** The channel cryptography; by default Web Crypto when the context has it, otherwise a pure JS one. */
  channelCrypto?: ChannelCrypto
}

/** How long a tab waits, at most, before asking the host for a session id again. */
const SESSION_ID_RETRY_MAX_MS = 30_000
/** How long one request for a session id may take before it is tried again. */
const SESSION_ID_TIMEOUT_MS = 10_000

export class ScopeCoordinator {
  /** The session id: the tab's, kept in its session storage; empty until the host gives a tab with none its own. */
  id: string

  /** Session-scoped storage: in-memory, lives while the tab is open. */
  readonly sessionStorage: ClientStorage
  /** Persistent-scoped storage: backed by localStorage, survives page reload. */
  readonly persistentStorage: ClientStorage

  readonly viewFactory = new Map<string, IViewFactory>()
  readonly viewMap = new Map<string, ViewScope>()

  formMap: FormMapType = {}

  isConnected = false
  path = ""
  baseWebSocketUtl = ""
  private popStateHandler: ((event: PopStateEvent) => void) | null = null
  navigatingFromPopState = false
  firstUriResponse = true

  readonly dataSecurity: DataSecurity
  readonly contextExchanger: FlushRequestContext
  readonly reconnectController: ReconnectController
  readonly viewGarbageCollector: ViewGarbageCollector
  private readonly outdatedMessage: string
  private readonly replacedMessage: string
  private readonly storagesReady: Promise<void>
  private readonly idReady: Promise<void>
  /** Counts each start and stop: a start that resumes after a stop (or a later start) does nothing. */
  private runs = 0

  constructor(syncNamespace: string, options: BridgeOptions = {}) {
    this.dataSecurity = new DataSecurity(options.channelCrypto)
    this.outdatedMessage = options.outdatedMessage ?? OUTDATED_MESSAGE
    this.replacedMessage = options.replacedMessage ?? REPLACED_MESSAGE

    this.viewMap.set(BROWSER_VSID, new ViewScope(BROWSER_VSID))

    // syncNamespace (e.g. '~rr:') qualifies keys for WebSocket sync and isolates
    // the shell's data from other shells on the same origin.
    // .secure uses AES-GCM encryption via IndexedDB (shared across shells).
    const encryptedStorage = new EncryptedLocalStorage(syncNamespace)
    const encryptedSession = new EncryptedLocalStorage(syncNamespace, sessionStorage)
    this.sessionStorage = new SessionStorageClientStorage(syncNamespace, () => encryptedSession)
    this.persistentStorage = new LocalStorageClientStorage(syncNamespace, () => encryptedStorage)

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

  registerView(viewId: string, factory: IViewFactory) {
    this.viewFactory.set(viewId, factory)
  }

  createView(vsid: string, props?: Record<string, unknown>) {
    const parts = vsid.split(/:/g)
    const viewCreator = this.viewFactory.get(parts[0])
    if (!viewCreator) {
      throw new Error(`No view registered for viewId: "${parts[0]}"`)
    }

    let viewScope = this.viewMap.get(vsid)
    if (!viewScope) {
      viewScope = new ViewScope(vsid)
      this.viewMap.set(vsid, viewScope)
    }

    return viewCreator(vsid, props ?? {})
  }

  connect() {
    this.reconnectController.checkNow()
  }

  bindView<T>(vsid: string) {
    let viewScope = this.viewMap.get(vsid)
    if (!viewScope) {
      viewScope = new ViewScope(vsid)
      this.viewMap.set(vsid, viewScope)
    }

    const [, setUpdateCount] = React.useState(0) // NOSONAR: bindView is called from function components only
    viewScope.forceUpdate = () => setUpdateCount((count) => count + 1)

    React.useEffect(() => {
      // NOSONAR: bindView is called from function components only
      this.viewGarbageCollector.mount(vsid)
      return () => {
        if (vsid !== BROWSER_VSID) {
          this.viewGarbageCollector.unmount(vsid)
        }
      }
    }, [])

    return { scope: viewScope.getValues() as T, viewScope }
  }

  onStart() {
    const run = ++this.runs
    const action = async () => {
      // The secure storages are read before the bootstrap ciphers them, and the connection needs the session id
      await Promise.all([this.storagesReady, this.idReady])
      if (run !== this.runs) {
        return // stopped (or started again) meanwhile
      }

      this.assureContextExchangerIsConnected()

      // Listen for browser back/forward using raw popstate
      // (pushState/replaceState do NOT fire popstate — no loop)
      if (this.popStateHandler) {
        globalThis.removeEventListener("popstate", this.popStateHandler)
      }
      this.popStateHandler = () => {
        const hash = globalThis.location.hash
        const newPath = hash && hash.length > 1 ? hash.substring(1) : "/"
        if (this.path !== newPath) {
          this.navigatingFromPopState = true
          this.onHistoryChange(newPath)
        }
      }
      globalThis.addEventListener("popstate", this.popStateHandler)

      const hash = globalThis.location.hash
      this.path = hash && hash.length > 1 ? hash.substring(1) : "/"

      this.setFormField(BROWSER_VSID, "p.path", this.path)
      this.submit(BROWSER_VSID, -1)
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

  onHistoryChange(path: string) {
    this.setFormField(BROWSER_VSID, "p.path", path)
    this.submit(BROWSER_VSID, -2)
  }

  /** Applies the scopes the host sent: a patch (`"~": true`) is merged into what the view has, any other replaces it. */
  applyScopes(scopes: { "#": string; "~"?: boolean }[]) {
    for (const scope of scopes) {
      if (!scope?.["#"]) {
        continue
      }
      const vsid = scope["#"]

      let viewScope = this.viewMap.get(vsid)
      if (!viewScope) {
        viewScope = new ViewScope(vsid)
        this.viewMap.set(vsid, viewScope)
      }

      if (scope[PATCH] === true) {
        viewScope.patchValues(scope)
      } else {
        viewScope.setValues(scope)
      }
    }
  }

  submit(vsid: string, eventId: number) {
    if (this.contextExchanger.outdated) {
      if (vsid === BROWSER_VSID && eventId === ON_ALERT_OK) {
        globalThis.location.reload()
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

  /**
   * The bridge stopped: the host refused its protocol version, or another tab took its session over. The browser view
   * alerts that the page must be reloaded, saying why.
   */
  showOutdated(replaced = false) {
    const view = this.viewMap.get(BROWSER_VSID)
    if (!view) {
      return
    }
    const scope = view.getValues() as BrowserScope
    scope.outdated = true
    scope.error = undefined
    scope.submitting = false
    scope.alertId = -1
    scope.alertArgs = [replaced ? this.replacedMessage : this.outdatedMessage]
    view.forceUpdate()
  }

  /**
   * Builds the bootstrap `storage` map, the first message after the handshake answer.
   * All values are ciphered with the connection key.
   */
  async buildBootstrapStorage(): Promise<Record<string, unknown> | null> {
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

    await addScope("session", this.sessionStorage)
    await addScope("persistent", this.persistentStorage)
    await addScope("persistent-secure", this.persistentStorage.secure)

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

    addScope(delta["session"] as Record<string, string>, this.sessionStorage)
    addScope(delta["persistent"] as Record<string, string>, this.persistentStorage)
    addScope(delta["persistent-secure"] as Record<string, string>, this.persistentStorage.secure, true)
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
