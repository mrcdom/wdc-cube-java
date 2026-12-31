import type { BrowserScope, FormMapType } from "./types"
import { SecretValue } from "./SecretValue"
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
import { ViewBinding } from "./ViewBinding"
import { DataSecurity } from "./DataSecurity"
import { FlushRequestContext } from "./FlushRequestContext"
import { ReconnectController } from "./ReconnectController"
import { ViewGarbageCollector } from "./ViewGarbageCollector"
import {
  ClientStorage,
  LocalStorageClientStorage,
  RELOADED_KEY,
  SECURE_KEY_PREFIX,
  SESSION_ID_KEY,
  SessionStorageClientStorage,
} from "./ClientStorage"
import { EncryptedLocalStorage } from "./EncryptedLocalStorage"
import { ClientFiles } from "./ClientFiles"
import { landed, resetHistory } from "./BrowserHistory"
import type { ChosenFile, DownloadValue, FileProgress } from "./ClientFiles"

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
  /**
   * The language and time zone the page tells the host, read before each message; by default the browser's
   * (`navigator.language`, `Intl.DateTimeFormat().resolvedOptions().timeZone`).
   */
  locale?: () => ClientLocale
}

/** The client's language (a BCP 47 tag) and time zone (an IANA zone); a value the page does not know is left out. */
export type ClientLocale = { language?: string; timeZone?: string }

/** The browser's language and time zone. */
export function browserLocale(): ClientLocale {
  const language = typeof navigator !== "undefined" ? navigator.language : undefined
  let timeZone: string | undefined
  try {
    timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone
  } catch {
    timeZone = undefined
  }
  return { language: language || undefined, timeZone: timeZone || undefined }
}

/** How long a tab waits, at most, before asking the host for a session id again. */
const SESSION_ID_RETRY_MAX_MS = 30_000
/** How long one request for a session id may take before it is tried again. */
const SESSION_ID_TIMEOUT_MS = 10_000

/** Why a page stopped: the host refused its version, another tab took its session over, or it can't be secured. */
export type StopReason = "outdated" | "takenOver" | "insecure"

/**
 * The client side of one remote application: the session id, the WebSocket exchange (through its
 * `FlushRequestContext`), the history and the scopes the host publishes, by vsid. It knows no UI technology: a
 * technology binding (such as `wdc-cube-java-remote-bridge-react`) draws each view from its binding (`viewBinding`,
 * `findView`), sets the binding's `forceUpdate` to draw it again, and tells the collector when a view enters and
 * leaves the screen (`viewGarbageCollector.mount`/`unmount`).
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
  baseWebSocketUrl = ""
  private popStateHandler: ((event: PopStateEvent) => void) | null = null
  /**
   * Whether the next address the host gives is the page's first: it takes the place of the browser's entry (the address
   * the page was opened at) instead of adding one.
   */
  firstAddressDue = true
  /**
   * Whether the browser's address changed while the page was not connected (a Back or Forward): the host was told
   * nothing, and the next address it gives takes the place of the entry the browser is at, so the two agree again.
   */
  addressMovedWhileDown = false

  readonly dataSecurity: DataSecurity
  readonly contextExchanger: FlushRequestContext
  readonly reconnectController: ReconnectController
  readonly viewGarbageCollector: ViewGarbageCollector
  /** The files the user chose, until the host reads them. */
  readonly clientFiles = new ClientFiles()
  private readonly saved = new Set<string>()
  private readonly outdatedMessage: string
  private readonly takenOverMessage: string
  private readonly insecureMessage: string
  /** The language and time zone the page tells the host ({@link BridgeOptions.locale}). */
  readonly locale: () => ClientLocale
  private readonly storagesReady: Promise<void>
  private readonly idReady: Promise<void>
  /** Counts each start and stop: a start that resumes after a stop (or a later start) does nothing. */
  private runs = 0

  /**
   * @param storageNamespace the prefix of the keys this page keeps in the browser's storage, apart from another page's
   *   on the same origin (as `'~rr:'`)
   * @param options the alerts in the user's language, and the channel's cryptography ({@link BridgeOptions})
   */
  constructor(storageNamespace = "", options: BridgeOptions = {}) {
    this.dataSecurity = new DataSecurity(options.channelCrypto)
    this.outdatedMessage = options.outdatedMessage ?? OUTDATED_MESSAGE
    this.takenOverMessage = options.takenOverMessage ?? TAKEN_OVER_MESSAGE
    this.insecureMessage = options.insecureMessage ?? INSECURE_MESSAGE
    this.locale = options.locale ?? browserLocale

    this.viewMap.set(BROWSER_VSID, new ViewBinding(BROWSER_VSID))

    // storageNamespace (e.g. '~rr:') isolates the shell's data from other shells on the same origin.
    // .secure uses AES-GCM encryption via IndexedDB (shared across shells).
    const encryptedStorage = new EncryptedLocalStorage(storageNamespace)
    const encryptedSession = new EncryptedLocalStorage(storageNamespace, sessionStorage)
    this.sessionStore = new SessionStorageClientStorage(storageNamespace, () => encryptedSession)
    this.persistentStore = new LocalStorageClientStorage(storageNamespace, () => encryptedStorage)

    // The tab's session id survives F5; a tab with none asks the host for its own
    const stored = sessionStorage.getItem(SESSION_ID_KEY)
    this.id = stored ?? ""
    this.idReady = stored ? Promise.resolve() : this.newSessionId()

    this.storagesReady = Promise.all([encryptedStorage.initialize(), encryptedSession.initialize()]).then(
      () => undefined,
      CAUTHED,
    )

    const contextPath = location.pathname.split("/")[1]

    this.baseWebSocketUrl =
      (document.location.protocol === "http:" ? "ws://" : "wss://") +
      document.location.host +
      "/" +
      (contextPath ?? "unknown")

    const slashPos = this.baseWebSocketUrl.indexOf("/", 10)
    if (slashPos != -1) {
      this.baseWebSocketUrl = this.baseWebSocketUrl.substring(0, slashPos)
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
      try {
        const answer = await fetch("/api/session/init", {
          cache: "no-store",
          signal: AbortSignal.timeout(SESSION_ID_TIMEOUT_MS),
        })
        if (answer.ok) {
          const { appId } = (await answer.json()) as { appId?: unknown }
          if (typeof appId === "string" && appId) {
            this.id = appId
            sessionStorage.setItem(SESSION_ID_KEY, appId)
            return
          }
          console.warn("Remote bridge: the host answered no session id")
        } else {
          console.warn(`Remote bridge: no session id from the host: HTTP ${answer.status}`)
        }
      } catch (error) {
        console.warn("Remote bridge: no session id from the host:", error)
      }
      await new Promise((resolve) => setTimeout(resolve, wait))
    }
  }

  getBaseWebSocketUrl() {
    return this.baseWebSocketUrl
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

  /** The binding of a live view; `null` once the host released it. */
  findView(vsid: string) {
    return this.viewMap.get(vsid) ?? null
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
      resetHistory()
      this.popStateHandler = () => {
        if (landed()) {
          return // the bridge's own step back over the entries an address took the place of
        }
        const hash = globalThis.location.hash
        const newPath = hash && hash.length > 1 ? hash.substring(1) : "/"
        if (this.path === newPath) {
          return
        }
        if (this.contextExchanger.down) {
          // not connected: the Back goes nowhere, and the host's address, once it answers, takes the entry back
          this.addressMovedWhileDown = true
          return
        }
        this.onHistoryChange(newPath)
      }
      globalThis.addEventListener("popstate", this.popStateHandler)

      // the page's address goes in the handshake (`path`) and in its start (`p.path`)
      const hash = globalThis.location.hash
      this.path = hash && hash.length > 1 ? hash.substring(1) : "/"
      this.firstAddressDue = true

      // straight into the form: a shell that starts while the page is down still starts at its address
      this.formDataOf(BROWSER_VSID)["p.path"] = this.path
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
  applyScopes(scopes: { "#": string; "~"?: boolean; [field: string]: unknown }[]) {
    for (const scope of scopes) {
      if (!scope?.["#"]) {
        continue
      }
      const vsid = scope["#"]
      this.viewGarbageCollector.sent(vsid)
      this.viewBinding(vsid).setScope(scope)
    }
  }

  /**
   * Sends a view's event, with the form fields set since the last one. Refused while the page is not connected (from a
   * drop until a handshake is answered): no request is made, nothing waits for the connection, and the fields set for
   * it are dropped, so nothing the user did meanwhile runs later; the page shows the connection's state from the
   * browser's scope (`error`). The bridge's own requests (the start, the keep-alive) are not refused. Whether it went.
   */
  submit(vsid: string, eventId: number): boolean {
    if (this.contextExchanger.outdated) {
      if (vsid === BROWSER_VSID && eventId === ON_ALERT_OK) {
        this.reloadPage()
      }
      return false
    }
    const silent = vsid === BROWSER_VSID
    return this.send(vsid, eventId, silent)
  }

  /** As {@link submit}, without the page's activity indicator. Whether it went. */
  submitSilent(vsid: string, eventId: number): boolean {
    if (this.contextExchanger.outdated) {
      return false
    }
    return this.send(vsid, eventId, true)
  }

  private send(vsid: string, eventId: number, silent: boolean): boolean {
    const own = vsid === BROWSER_VSID && (eventId === ON_START || eventId === ON_KEEP_ALIVE)
    const oldFormMap = this.formMap
    this.formMap = {}
    if (this.contextExchanger.down && !own) {
      this.clientFiles.forgetIn(oldFormMap)
      return false
    }
    this.contextExchanger.submit(oldFormMap, vsid, eventId, silent)
    return true
  }

  /**
   * The page went down: the form fields its views set for an event that has not gone are dropped, with the files they
   * name, so nothing the user did before the drop goes with an event after it; none is kept until a handshake is
   * answered (see {@link setFormField}).
   */
  dropForm() {
    this.clientFiles.forgetIn(this.formMap)
    this.formMap = {}
  }

  /** A value that goes out ciphered with the key of the connection it goes on (a password). */
  setSecretFormField(vsid: string, fieldName: string, fieldValue: string) {
    this.setFormField(vsid, fieldName, new SecretValue(fieldValue))
  }

  /** Sets a form field for the next event; while the page is not connected, none is kept (see {@link submit}). */
  setFormField(vsid: string, fieldName: string, fieldValue: unknown) {
    if (this.contextExchanger.down) {
      return
    }
    this.formDataOf(vsid)[fieldName] = fieldValue
  }

  /** The form data of a view for the next event, made the first time. */
  private formDataOf(vsid: string): Record<string, unknown> {
    let formData = this.formMap[vsid] as Record<string, unknown>
    if (!formData) {
      formData = {}
      this.formMap[vsid] = formData
    }
    return formData
  }

  /**
   * What the user typed in a field of a form (a generated emitter's writer): the value goes in the view's form data and
   * the view's scope holds it, both under the field's name, so the view shows what was typed and a value the host
   * writes back is a change it sees. While the page is not connected neither is kept (see {@link submit}).
   */
  setField(vsid: string, name: string, value: unknown) {
    if (this.contextExchanger.down) {
      return
    }
    this.setFormField(vsid, name, value)
    this.viewMap.get(vsid)?.setField(name, value)
  }

  /**
   * Keeps the files the user chose, for the host to read when its presenter asks for them, and tells what an event
   * sends of them (each one's id, name, size and type); a generated emitter sends them so.
   */
  chooseFiles(files: Iterable<Blob & { name?: string }> | ArrayLike<Blob & { name?: string }>): ChosenFile[] {
    if (!this.isConnected) {
      // like every input while the page says it is not connected: none is kept, and none was chosen
      return []
    }
    return this.clientFiles.choose(files)
  }

  /** Tells `listener` how each file the host reads goes out; returns what stops telling it. */
  onFileProgress(listener: (progress: FileProgress) => void): () => void {
    return this.clientFiles.onProgress(listener)
  }

  /** The address a download is fetched at, or `null` for one with none. */
  downloadUrl(download: DownloadValue | null | undefined): string | null {
    if (!download?.url) {
      return null
    }
    const base = this.reconnectController.url.replace(/^ws/, "http") + "/"
    return new URL(download.url, base).href
  }

  /**
   * Saves a download, or opens it when it is `inline`, once: a view that draws the same download again saves nothing
   * more (the host takes it out of its field once it is fetched).
   */
  saveDownload(download: DownloadValue | null | undefined) {
    const url = this.downloadUrl(download)
    if (!url || !download || this.saved.has(url)) {
      return
    }
    this.saved.add(url)
    const link = document.createElement("a")
    link.href = url
    if (download.inline) {
      link.target = "_blank"
      link.rel = "noopener"
    } else {
      link.download = download.name ?? ""
    }
    link.style.display = "none"
    document.body.appendChild(link)
    link.click()
    link.remove()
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
   * The page can't go on: the host refused its protocol version (`outdated`), another tab or window took its session
   * over (`takenOver`), or it can't make the key of its connection (`insecure`). Nothing more goes out, it never
   * reconnects — an attempt to connect again in progress is dropped, and the browser view no longer shows it — and the
   * browser view alerts why, in the text the page gave for the reason ({@link BridgeOptions}); its OK reloads the page.
   * A page stops once: a later reason does not replace the first.
   */
  stop(reason: StopReason) {
    if (this.outdated) {
      return
    }
    this.contextExchanger.halt()
    this.reconnectController.reset()
    this.clientFiles.clear()
    const view = this.viewMap.get(BROWSER_VSID)
    if (!view) {
      return
    }
    const scope = view.getScope() as BrowserScope
    const text =
      reason === "takenOver"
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
   * The host does not know this page's session (close 4001): the id kept in the tab is forgotten, and the page reloads
   * to take the one the host gives. When the reloaded page is refused too, before any handshake was answered,
   * reloading again would loop: the page stops instead, out of date.
   */
  sessionInvalid() {
    // the id the host refused is no one's: forgotten first, whether the page reloads or stops
    sessionStorage.removeItem(SESSION_ID_KEY)
    if (sessionStorage.getItem(RELOADED_KEY) !== null) {
      sessionStorage.removeItem(RELOADED_KEY)
      this.stop("outdated")
      return
    }
    sessionStorage.setItem(RELOADED_KEY, "1")
    this.reloadPage()
  }

  /** The host accepted this page's session (it answered a handshake): a later refusal may reload the page again. */
  sessionAccepted() {
    sessionStorage.removeItem(RELOADED_KEY)
  }

  /**
   * What the page keeps, for the first message after a handshake: each scope's entries, ciphered with the connection's
   * key; `null` when nothing is kept.
   */
  async storageForTheHost(): Promise<Record<string, Record<string, string>> | null> {
    const result: Record<string, Record<string, string>> = {}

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
   * Values are deciphered; a value that is not a text (`null`, a number, an object), or an empty one, means removal. A
   * value that does not authenticate is refused (the key keeps what it had).
   */
  async applyStorageDelta(delta: Record<string, unknown>): Promise<void> {
    await this.storeDeciphered(this.decipherStorageDelta(delta))
  }

  /**
   * Starts deciphering a storage delta received from the server, with the key of the connection it came on: each
   * entry, with the value deciphered or `null` (removal: a value that is not a text, or an empty one, is never
   * deciphered). The key is taken now, so a connection that opens before the
   * entries are stored does not change it.
   */
  decipherStorageDelta(delta: Record<string, unknown>): DecipheredStorageEntry[] {
    const entries: DecipheredStorageEntry[] = []
    const addScope = (scope: Record<string, unknown> | undefined, store: ClientStorage, secure = false) => {
      if (!scope) return
      for (const [key, ciphered] of Object.entries(scope)) {
        if (!secure && key.startsWith(SECURE_KEY_PREFIX)) {
          // the secure scope's values are kept under that prefix, next to the plain ones: refused in a plain scope
          console.warn(`Remote bridge: a plain scope's key may not start with ${SECURE_KEY_PREFIX}: ${key}`)
          continue
        }
        if (store instanceof SessionStorageClientStorage && store.reserves(key)) {
          // the tab's session id and the mark of a reload are the bridge's: the host cannot change them
          console.warn(`Remote bridge: the host may not write the bridge's own key: ${key}`)
          continue
        }
        entries.push({
          store,
          key,
          value:
            typeof ciphered === "string" && ciphered
              ? this.dataSecurity.b64Decipher(ciphered).then(
                  (text) => ({ text }),
                  (error: unknown) => ({ error }),
                )
              : null,
        })
      }
    }

    addScope(delta["session"] as Record<string, unknown>, this.sessionStore)
    addScope(delta["persistent"] as Record<string, unknown>, this.persistentStore)
    addScope(delta["persistent-secure"] as Record<string, unknown>, this.persistentStore.secure, true)
    return entries
  }

  /**
   * Stores the entries of a deciphered storage delta, in order: a `null` value removes the key, one that does not
   * authenticate is refused (the key keeps what it had).
   */
  async storeDeciphered(entries: DecipheredStorageEntry[]): Promise<void> {
    for (const { store, key, value } of entries) {
      if (!value) {
        store.remove(key)
        continue
      }
      const deciphered = await value
      if ("text" in deciphered) {
        store.set(key, deciphered.text)
      } else {
        CAUTHED(deciphered.error)
      }
    }
  }
}

/** An entry of a storage delta the server sent: its value being deciphered, or `null` for its removal. */
export type DecipheredStorageEntry = {
  store: ClientStorage
  key: string
  value: Promise<{ text: string } | { error: unknown }> | null
}
