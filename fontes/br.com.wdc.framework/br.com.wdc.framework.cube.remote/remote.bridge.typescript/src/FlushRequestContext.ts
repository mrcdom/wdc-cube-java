import type { DecipheredStorageEntry, ScopeCoordinator } from "./ScopeCoordinator"
import type { BrowserScope, FormMapType } from "./types"
import { SecretValue } from "./SecretValue"
import { showAddress } from "./BrowserHistory"
import type { FileRequest } from "./ClientFiles"
import {
  BROWSER_VSID,
  CAUTHED,
  CLOSE_SESSION_INVALID,
  CLOSE_SESSION_REPLACED,
  CLOSE_UNSUPPORTED_PROTOCOL,
  KEEP_ALIVE_INTERVAL,
  PENDING_HOLD_MS,
  PROTOCOL_VERSION,
} from "./constants"

/** A message from the host, after the handshake (docs/bridge-skeleton-protocol.md §9). */
/** A timer's handle, as the runtime's `setTimeout` gives it; `0` for none. */
type Timer = ReturnType<typeof globalThis.setTimeout> | 0

type HostMessage = {
  requestId?: number
  storage?: Record<string, unknown>
  uri?: string
  /** The address takes the place of the history's current entry, as the application asked. */
  uriReplace?: boolean
  /** With `uriReplace`: the places whose entries just before the current one the address takes the place of too. */
  uriReplaceUnder?: unknown
  scopes?: { "#": string; "~"?: boolean; [field: string]: unknown }[]
  pending?: boolean
  /** The files the host reads: the client answers each in binary frames, at once, also while a hold keeps the rest. */
  fileRequests?: FileRequest[]
  releasedViews?: string[]
  activeViews?: string[]
}

export class FlushRequestContext {
  private readonly app: ScopeCoordinator
  private readonly onVisibilityChange = () => {
    if (!document.hidden && this.isReady()) {
      this.keepAliveNow()
    }
  }

  socket: WebSocket | null
  /**
   * Whether the host answered a handshake of this page, on any of its sockets. Until then none of the page's requests
   * went out, so the host ran none: the handshake says the page is new (`newPage`). After it, the page is not new, even
   * while it saw no request answered: the ones it sent on a socket that dropped may have run, and the host answers
   * with the last one that did.
   */
  private pageAnswered = false
  /** The request of the last Back or Forward whose answer has not been drawn; `null` when none waits. */
  historyRequestId: number | null = null
  /**
   * Whether the page is not connected: from the moment its socket drops until a handshake is answered. Meanwhile the
   * page takes no event of its views (see `ScopeCoordinator.submit`). A page that never connected yet is not down: its
   * start waits for the first connection.
   */
  down = false
  requestMap = new Map<number, FormMapType>()
  lastSentRequestId = -1
  requestCount = 0
  lastProcessedId = -1
  keepAliveHandler: Timer = 0
  pendingKeepAlive: Timer = 0
  private submittingTimer: Timer = 0
  private submittingTimeout: Timer = 0
  private readonly userRequestIds = new Set<number>()
  /**
   * The step of the user's each message came in: `in` while one runs (an action's progress), `ends` for the message that
   * answers it. Each request of the user's is a step: two clicks before an answer are two, and the answer to the first
   * ends its step. Taken as the message arrives, before its answered requests are dropped, and read when it is drawn,
   * which a hold may delay.
   */
  private readonly steps = new WeakMap<HostMessage, "in" | "ends">()
  /**
   * What each message changed in the page's storage, its values being deciphered with the key of the connection it
   * came on, taken as it arrives: a hold may draw it after that connection is gone.
   */
  private readonly storageDeltas = new WeakMap<HostMessage, DecipheredStorageEntry[]>()
  /** The running step has made a new entry in the browser's history: its later addresses take the place of it. */
  private stepAddressShown = false
  /** The connection is open and waits for the host's answer to its handshake: nothing else may go out. */
  private handshaking = false
  /**
   * The first message after the handshake answer has not gone out yet: it goes at once, with the requests that waited
   * or a keep-alive, and carries what the page keeps (`storage`).
   */
  private firstMessageDue = false
  /**
   * The language and time zone the last message told, as `language|timeZone`, on this connection; `null` before the
   * first message after the handshake, which always tells them.
   */
  private localeSent: string | null = null
  /** The page stopped (refused version, session taken over, no secure channel): nothing goes out, no reconnection. */
  outdated = false
  /** Incoming messages, handled one at a time, in order (the handshake answer is asynchronous). */
  private inbox: Promise<void> = Promise.resolve()
  /** Outgoing requests, one flush at a time, in order (ciphering a secret is asynchronous). */
  private outbox: Promise<void> = Promise.resolve()
  /**
   * The messages held since a navigation's message that said loads are still pending (§9.3), in the order they came;
   * `null` when nothing is held.
   */
  private held: HostMessage[] | null = null
  /** Ends the hold when the message that says the loads are answered does not come in time. */
  private holdTimer: Timer = 0

  constructor(app: ScopeCoordinator) {
    this.app = app
    this.socket = null
    document.addEventListener("visibilitychange", this.onVisibilityChange)
  }

  /** The request just submitted is a Back or Forward of the browser's: its answer gives the entry the browser is at. */
  historyRequested() {
    this.historyRequestId = this.requestCount - 1
  }

  /** Resolves once the messages that came so far are handled. */
  whenIdle(): Promise<void> {
    return this.inbox
  }

  submit(formMap: FormMapType, vsid: string, eventId: number, silent = false) {
    this.cancelPendingKeepAlive()

    formMap.requestId = this.requestCount++
    if (formMap.event) {
      formMap.event.push(vsid + ":" + eventId)
    } else {
      formMap.event = [vsid + ":" + eventId]
    }
    this.requestMap.set(formMap.requestId, formMap)

    if (!silent) {
      this.userRequestIds.add(formMap.requestId)
    }

    this.resetKeepAliveTimer()
    this.flush()
  }

  /** Sends what waits, after any flush still going out: the requests go in order. */
  flush() {
    this.outbox = this.outbox.then(() => this.flushNow()).catch(CAUTHED)
  }

  private async flushNow() {
    // NOSONAR: complexity is inherent to the WebSocket protocol handling
    const { socket, lastSentRequestId, requestCount, requestMap } = this

    if (!socket || !this.isReady()) {
      return
    }

    const requestObj: Record<string, unknown> = { event: [] }
    let hasData = false

    for (let i = lastSentRequestId + 1; i < requestCount; i++) {
      const requestItemObj = requestMap.get(i)
      if (!requestItemObj) {
        continue
      }

      for (const key of Object.keys(requestItemObj)) {
        const value = requestItemObj[key]
        if (value && key !== "requestId") {
          if (key === "event") {
            for (const item of value as string[]) {
              ;(requestObj.event as string[]).push(item)
            }
          } else {
            let formData = requestObj[key] as object
            if (!formData) {
              formData = {}
              requestObj[key] = formData
            }
            Object.assign(formData, value)
          }
        }
      }
      requestObj.requestId = i
      hasData = true
    }

    if (!hasData) {
      if (this.firstMessageDue) {
        // the first message after the handshake goes even with nothing queued: it brings what the page keeps
        this.app.onKeepAlive()
      }
      return
    }

    // secrets ciphered now, with the key of the connection they go on
    await this.cipherSecrets(requestObj)
    let storage: Record<string, unknown> | null = null
    if (this.firstMessageDue) {
      try {
        storage = await this.app.storageForTheHost()
      } catch (error) {
        CAUTHED(error) // the first message goes without the storage
      }
    }
    if (this.socket !== socket || !this.isReady()) {
      return // the connection changed meanwhile: the next one's handshake flushes these again
    }
    this.lastSentRequestId = requestObj.requestId as number
    if (this.firstMessageDue) {
      this.firstMessageDue = false
      this.localeSent = null
      if (storage) {
        requestObj.storage = storage
      }
    }
    this.addLocale(requestObj)
    socket.send(JSON.stringify(requestObj))
    if (this.userRequestIds.size > 0) {
      this.startSubmitting()
    }
  }

  /**
   * Tells the host the page's language and time zone in the first message after the handshake, and again when either
   * changed since the last message told them; values the page does not know are left out, and so is the field.
   */
  private addLocale(requestObj: Record<string, unknown>) {
    let told: { language?: string; timeZone?: string } = {}
    try {
      told = this.app.locale() ?? {}
    } catch (error) {
      CAUTHED(error)
    }
    const locale: Record<string, string> = {}
    if (typeof told.language === "string" && told.language.trim() !== "") locale.language = told.language
    if (typeof told.timeZone === "string" && told.timeZone.trim() !== "") locale.timeZone = told.timeZone
    const key = (locale.language ?? "") + "|" + (locale.timeZone ?? "")
    if (key === this.localeSent) return
    this.localeSent = key
    if (key !== "|") {
      requestObj.locale = locale
    }
  }

  /** Ciphers, in place, each secret value of the request's form data with the current connection key. */
  private async cipherSecrets(requestObj: Record<string, unknown>) {
    for (const value of Object.values(requestObj)) {
      if (value && typeof value === "object" && !Array.isArray(value)) {
        const form = value as Record<string, unknown>
        for (const [name, field] of Object.entries(form)) {
          if (field instanceof SecretValue) {
            form[name] = await this.app.dataSecurity.b64Cipher(field.text)
          }
        }
      }
    }
  }

  /**
   * The socket dropped: a page a handshake answered is down, and what its views set for an event that has not gone is
   * dropped. A page never answered is not down: its start waits for the first connection.
   */
  private goDown() {
    if (!this.pageAnswered) {
      return
    }
    this.down = true
    this.app.dropForm()
  }

  /** The connection is open and its handshake is done. */
  private isReady() {
    return this.socket?.readyState === WebSocket.OPEN && !this.handshaking && !this.outdated
  }

  open(url: string) {
    if (this.outdated) {
      return
    }
    if (this.socket && (this.socket.readyState === WebSocket.OPEN || this.socket.readyState === WebSocket.CONNECTING)) {
      return
    }

    const app = this.app

    const socket = (this.socket = new WebSocket(url, ["wdc"]))
    ;(socket as unknown as Record<string, unknown>).withCredentials = true

    const handleDisconnect = () => {
      if (this.socket !== socket) {
        return
      }
      this.socket = null
      this.handshaking = false
      this.firstMessageDue = false
      this.goDown()
      app.isConnected = false
      // what is held came on this connection, which the host counts as delivered: it is applied, its storage and
      // its answered requests included (§15.3: a reattached session then sends every scope whole again)
      this.releaseHeldLater(this.held)
      this.stopKeepAliveChecks()
      this.userRequestIds.clear()
      // the step that ran ends here: its requests go again, and their answers make no step of their own
      this.stepAddressShown = false
      this.stopSubmitting()
      if (!this.outdated) {
        app.reconnectController.reconnect()
      }
    }

    socket.onopen = () => {
      app.isConnected = true
      this.handshaking = true
      this.firstMessageDue = false
      app.dataSecurity.startHandshake().then(
        (clientKey) => {
          if (this.socket !== socket || socket.readyState !== WebSocket.OPEN) {
            return
          }
          try {
            socket.send(
              JSON.stringify({
                requestId: this.lastProcessedId,
                newPage: !this.pageAnswered,
                path: app.path,
                clientKey,
                appId: app.id,
                protocol: PROTOCOL_VERSION,
              }),
            )
          } catch (error) {
            // the hello could not be sent (the socket closed meanwhile): no failure to make the key, the next
            // connection tries again
            console.warn("Remote bridge: the hello could not be sent", error)
            socket.close()
          }
        },
        (error: unknown) => {
          // no key pair (a channel cryptography that needs Web Crypto, on plain HTTP), so no handshake a host takes,
          // and trying again fails the same way: stop, and tell the user why
          console.warn("Remote bridge: the key pair of the handshake could not be made", error)
          app.stop("insecure")
          socket.close()
        },
      )
    }

    socket.onerror = () => {
      handleDisconnect()
    }

    socket.onclose = (event: CloseEvent) => {
      if (this.socket !== socket) {
        return // a connection this bridge let go of already: what the host says on it is about no page
      }
      if (event.code === CLOSE_SESSION_REPLACED) {
        // another tab or window took the session over: stop, and do not reconnect, which would take it back
        app.stop("takenOver")
        handleDisconnect()
        return
      }
      if (event.code === CLOSE_SESSION_INVALID) {
        // the host does not know the session: the page reloads, to take another, or stops when refused again
        app.sessionInvalid()
        if (this.outdated) {
          handleDisconnect()
          return
        }
        // the connection ends as any other does, without reconnecting: the page reloads instead
        this.socket = null
        this.handshaking = false
        this.firstMessageDue = false
        this.goDown()
        app.isConnected = false
        this.releaseHeldLater(this.held)
        this.stopKeepAliveChecks()
        this.userRequestIds.clear()
        this.stepAddressShown = false
        this.stopSubmitting()
        return
      }
      if (event.code === CLOSE_UNSUPPORTED_PROTOCOL) {
        app.stop("outdated")
      }
      handleDisconnect()
    }

    socket.onmessage = (e) => {
      const data = e.data as string
      this.inbox = this.inbox
        .then(() => (this.socket === socket ? this.handleMessage(socket, data) : undefined))
        .catch(CAUTHED)
    }
  }

  /**
   * The answer to the handshake: the connection's key, and the last request the host ran — the queue drops what it
   * answered and sends the rest again, in the first message, which goes at once. The rest of it (an address, scopes)
   * is drawn as in any message. Returns whether the answer is this connection's.
   */
  private async handleHandshakeAnswer(socket: WebSocket, answer: HostMessage & Record<string, unknown>) {
    if (
      answer.protocol !== PROTOCOL_VERSION ||
      typeof answer.serverKey !== "string" ||
      typeof answer.requestId !== "number"
    ) {
      throw new Error("Unexpected handshake answer: " + JSON.stringify(answer))
    }

    const app = this.app
    if (!(await app.dataSecurity.completeHandshake(answer.serverKey, app.id))) {
      return false // a newer connection began its handshake meanwhile: this answer is for no connection
    }
    if (this.socket !== socket) {
      return false
    }
    app.sessionAccepted()
    this.handshaking = false
    this.down = false
    this.pageAnswered = true
    app.reconnectController.connected()

    const answered = answer.requestId
    this.dropAnswered(answered)
    this.lastSentRequestId = Math.max(answered, this.lastProcessedId)
    // the host ran, under this session id, requests this page did not make (another page's): this page numbers its
    // next one after them, or the host would take it for one it already ran
    if (answered >= this.requestCount) {
      this.requestCount = answered + 1
    }

    this.firstMessageDue = true
    this.initKeepAliveChecks()
    return true
  }

  private async handleMessage(socket: WebSocket, data: string) {
    const app = this.app
    let response: HostMessage & Record<string, unknown>
    try {
      response = JSON.parse(data)
    } catch (error) {
      console.warn("Remote bridge: a message that is no JSON was discarded", error)
      return
    }
    if (response === null || typeof response !== "object" || Array.isArray(response)) {
      return
    }

    if (response.error === "unsupported-protocol") {
      // the host does not speak this bridge's version (`protocols` says which it does): the page is out of date
      console.warn(
        `Remote bridge: the host speaks protocol ${JSON.stringify(response.protocols)}, this page ${PROTOCOL_VERSION}`,
      )
      this.app.stop("outdated")
      socket.close()
      return
    }

    if (this.handshaking) {
      try {
        if (!(await this.handleHandshakeAnswer(socket, response))) {
          return
        }
      } catch (error) {
        CAUTHED(error)
        socket.close()
        return
      }
      // the first message goes at once, also while what the answer draws is held
      this.flush()
    } else if (app.reconnectController.count > 0) {
      // the connection is back once the host answers past the handshake: a session it could not make closes the
      // socket right after the handshake's answer (1011), and the next attempt waits longer
      app.reconnectController.reset()
    }

    if (Array.isArray(response.fileRequests) && response.fileRequests.length > 0) {
      // the presenter waits for these, and its answer for it: they go now, not when the message is drawn
      app.clientFiles
        .answer(response.fileRequests, (frame) => {
          if (this.socket !== socket || socket.readyState !== WebSocket.OPEN) {
            return false
          }
          socket.send(frame)
          return true
        })
        .catch(CAUTHED)
    }

    if (this.userRequestIds.size > 0 && typeof response.requestId === "number") {
      this.steps.set(response, Math.min(...this.userRequestIds) <= response.requestId ? "ends" : "in")
    }
    if (response.storage && typeof response.storage === "object") {
      this.storageDeltas.set(response, app.decipherStorageDelta(response.storage as Record<string, unknown>))
    }

    if (this.held) {
      this.held.push(response)
      if (response.pending !== true) {
        await this.releaseHeld()
      }
      return
    }
    if (response.uri && response.pending === true) {
      // a navigation whose loads are still on their way: the screen the user is on stays until they are answered, and
      // is busy, whoever started the navigation: the user does not act on a screen about to be replaced
      const held = (this.held = [response])
      this.holdTimer = globalThis.setTimeout(() => this.releaseHeldLater(held), PENDING_HOLD_MS)
      this.startSubmitting()
      return
    }

    await this.applyMessages([response])
  }

  /** Applies the messages held, in order, in one drawing. */
  private async releaseHeld() {
    const held = this.held
    if (!held) {
      return
    }
    this.held = null
    globalThis.clearTimeout(this.holdTimer)
    this.holdTimer = 0
    await this.applyMessages(held)
  }

  /** Releases that hold, after the messages already on their way in, unless it was released meanwhile. */
  private releaseHeldLater(held: HostMessage[] | null) {
    if (!held) {
      return
    }
    this.inbox = this.inbox.then(() => (this.held === held ? this.releaseHeld() : undefined)).catch(CAUTHED)
  }

  /**
   * Applies the host's messages, in order. What they draw is applied at once, all of it before React renders; what
   * they changed in the page's storage, deciphered with the key of the connection each came on (taken as it arrived),
   * after it, in the same order.
   */
  private async applyMessages(responses: HostMessage[]) {
    const storage = responses.flatMap((response) => this.storageDeltas.get(response) ?? [])
    for (const response of responses) {
      this.applyMessage(response)
    }
    await this.app.storeDeciphered(storage)

    this.flush()
    if (this.userRequestIds.size > 0) {
      this.startSubmitting()
    } else {
      this.stopSubmitting()
    }
  }

  /** The queue drops the requests the host says it ran, up to `requestId`. */
  private dropAnswered(requestId: number) {
    for (let i = this.lastProcessedId + 1; i <= requestId; i++) {
      this.requestMap.delete(i)
      this.userRequestIds.delete(i)
      this.lastProcessedId = i
    }
  }

  private applyMessage(response: HostMessage) {
    const app = this.app

    if (typeof response.requestId === "number") {
      this.dropAnswered(response.requestId)
    }

    // while a Back or Forward waits for its answer, the browser is at the entry the user went to: an address from
    // before that answer (the one the answer to a handshake brings) changes nothing
    const back = this.historyRequestId
    const step = this.steps.get(response)
    if (response.uri && (back === null || (typeof response.requestId === "number" && response.requestId >= back))) {
      app.path = response.uri
      // the page's first address, and the answer to a Back, take the place of the browser's entry; so does every address
      // of a step after the one that made its entry (an action's progress, and then its answer): one entry per step
      // and so does an address the application said replaces the entry, and the entries before it under the places it
      // names, which goes back to the entry before them when it is that address (a dialog opened from a list and closed)
      // and the host's address after a Back or Forward made while the page was not connected, which the host never saw
      const asked =
        response.uriReplace === true && back === null ? namesOf(response.uriReplaceUnder) : null
      const replace =
        asked !== null ||
        back !== null ||
        app.firstAddressDue ||
        app.addressMovedWhileDown ||
        (step !== undefined && this.stepAddressShown)
      if (showAddress(response.uri, replace, asked) && step !== undefined) {
        this.stepAddressShown = true
      }
      app.firstAddressDue = false
      app.addressMovedWhileDown = false
      this.historyRequestId = null
    }
    if (step === "ends") {
      this.stepAddressShown = false
    }

    if (response.scopes) {
      app.applyScopes(response.scopes)
    }

    // after the scopes that let go of them
    if (response.releasedViews) {
      app.viewGarbageCollector.released(response.releasedViews)
    }
    if (response.activeViews) {
      app.viewGarbageCollector.active(response.activeViews)
    }
  }

  /**
   * The page stopped ({@link ScopeCoordinator.stop}): nothing more goes out, no keep-alive, the user's requests are
   * forgotten and the activity indicator goes.
   */
  halt() {
    this.outdated = true
    this.handshaking = false
    this.stopKeepAliveChecks()
    this.cancelPendingKeepAlive()
    this.userRequestIds.clear()
    this.stopSubmitting()
  }

  close() {
    this.releaseHeldLater(this.held)
    if (this.socket) {
      this.socket.close()
      this.socket = null
    }
  }

  private initKeepAliveChecks() {
    this.stopKeepAliveChecks()
    this.keepAliveHandler = globalThis.setTimeout(this.keepAlive, KEEP_ALIVE_INTERVAL)
  }

  private stopKeepAliveChecks() {
    globalThis.clearTimeout(this.keepAliveHandler)
    this.keepAliveHandler = 0
  }

  private keepAliveNow() {
    this.cancelPendingKeepAlive()
    if (this.isReady()) {
      this.pendingKeepAlive = globalThis.setTimeout(() => {
        this.pendingKeepAlive = 0
        if (this.isReady()) {
          this.app.onKeepAlive()
        }
      }, 80)
    }
  }

  private cancelPendingKeepAlive() {
    if (this.pendingKeepAlive !== 0) {
      globalThis.clearTimeout(this.pendingKeepAlive)
      this.pendingKeepAlive = 0
    }
  }

  private resetKeepAliveTimer() {
    if (this.keepAliveHandler !== 0) {
      this.stopKeepAliveChecks()
      this.keepAliveHandler = globalThis.setTimeout(this.keepAlive, KEEP_ALIVE_INTERVAL)
    }
  }

  private startSubmitting() {
    if (this.submittingTimer === 0) {
      this.submittingTimer = globalThis.setTimeout(() => {
        this.submittingTimer = 0
        this.applySubmitting(true)
      }, 200)
    }
    if (this.submittingTimeout === 0) {
      this.submittingTimeout = globalThis.setTimeout(() => {
        this.submittingTimeout = 0
        this.stopSubmitting()
      }, 15_000)
    }
  }

  private stopSubmitting() {
    if (this.submittingTimer !== 0) {
      globalThis.clearTimeout(this.submittingTimer)
      this.submittingTimer = 0
    }
    if (this.submittingTimeout !== 0) {
      globalThis.clearTimeout(this.submittingTimeout)
      this.submittingTimeout = 0
    }
    this.applySubmitting(false)
  }

  private applySubmitting(value: boolean) {
    const view = this.app.viewMap.get(BROWSER_VSID)
    if (view) {
      const scope = view.getScope() as BrowserScope
      if (scope.submitting !== value) {
        scope.submitting = value
        view.forceUpdate()
      }
    }
  }

  private readonly keepAlive = () => {
    this.stopKeepAliveChecks()
    this.keepAliveNow()
    this.keepAliveHandler = globalThis.setTimeout(this.keepAlive, KEEP_ALIVE_INTERVAL)
  }
}

/** The places' names an address that replaces names: a list of texts, or none when it is anything else. */
function namesOf(raw: unknown): ReadonlySet<string> {
  return new Set(Array.isArray(raw) ? raw.filter((name): name is string => typeof name === "string") : [])
}
