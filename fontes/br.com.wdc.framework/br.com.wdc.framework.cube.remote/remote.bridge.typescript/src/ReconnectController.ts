import type { ScopeCoordinator } from "./ScopeCoordinator"
import type { BrowserScope } from "./types"
import { BROWSER_VSID } from "./constants"

export class ReconnectController {
  app: ScopeCoordinator
  count = 0
  reconnectHandler: ReturnType<typeof globalThis.setInterval> | 0 = 0
  delay = 0

  constructor(app: ScopeCoordinator) {
    this.app = app
  }

  /**
   * The session's WebSocket address, read when a connection opens, once the session id is known: it carries only the
   * id's route, the part before the dot, which opens nothing; the handshake proves the session with the whole id.
   */
  get url() {
    return this.app.getBaseWebSocketUrl() + "/dispatcher/" + routeOf(this.app.id)
  }

  close() {
    clearInterval(this.reconnectHandler)
    this.reconnectHandler = 0
  }

  /**
   * The socket dropped: one more failed attempt, shown on the browser's scope as data (`numAttempt`, `delay`), and the
   * countdown to the next one starts.
   */
  reconnect() {
    const app = this.app

    this.count++
    this.delay = Math.min(2000 * this.count, 120000)

    {
      const bvView = app.viewMap.get(BROWSER_VSID)
      if (bvView) {
        const bvScope = bvView.getScope() as BrowserScope
        bvScope.error = {
          numAttempt: this.count,
          delay: this.delay,
        }
        bvView.forceUpdate()
      }
    }

    if (this.reconnectHandler === 0) {
      this.reconnectHandler = globalThis.setInterval(() => this.check(), 1000)
    }
  }

  check() {
    const app = this.app
    if (app.contextExchanger.outdated) {
      this.close()
      return
    }
    const bvView = app.viewMap.get(BROWSER_VSID)
    if (!bvView) {
      this.reset()
      return
    }

    if (app.isConnected) {
      this.pause()
      return
    }

    const bvScope = bvView.getScope() as BrowserScope
    bvScope.error = {
      numAttempt: this.count,
      delay: this.delay,
    }

    if (this.delay > 0) {
      this.delay -= 1000
      this.delay < 0 && (this.delay = 0)
      bvScope.error.delay = this.delay
    }

    bvView.forceUpdate()

    if (this.delay <= 0) {
      globalThis.setTimeout(app.assureContextExchangerIsConnected, 16)
    }
  }

  /** The browser view no longer shows an attempt: its error goes, and the rest of its scope stays. */
  private clearAttempt() {
    const browserView = this.app.viewMap.get(BROWSER_VSID)
    if (browserView && "error" in browserView.getScope()) {
      delete browserView.getScope().error
      browserView.forceUpdate()
    }
  }

  /**
   * A connection is open: the countdown stops, but the count stays, so a session the host closes again right away
   * (1011) is tried again after a longer wait; only an answer after the handshake starts the count over (`reset`). The
   * attempt stays on the browser's scope, with no time left, until the handshake is answered ({@link connected}):
   * until then the page takes no event, and shows it.
   */
  pause() {
    this.delay = 0
    clearInterval(this.reconnectHandler)
    this.reconnectHandler = 0
    const browserView = this.app.viewMap.get(BROWSER_VSID)
    if (!browserView) {
      return
    }
    const browserScope = browserView.getScope() as BrowserScope
    if (!browserScope.error || browserScope.error.delay === 0) {
      return
    }
    browserScope.error = { ...browserScope.error, delay: 0 }
    browserView.forceUpdate()
  }

  /** A handshake was answered: the page takes events again, and the attempt goes. The count stays. */
  connected() {
    this.clearAttempt()
  }

  /** The host answered on this connection: the session works, and the count of attempts starts over. */
  reset() {
    this.clearAttempt()

    this.count = 0
    this.delay = 0

    clearInterval(this.reconnectHandler)
    this.reconnectHandler = 0
  }

  checkNow() {
    this.delay = 0
    this.check()
  }
}

/** The route of a session id: its part before the dot, which a socket's path and a download's address carry. */
export function routeOf(sessionId: string): string {
  const dot = sessionId.indexOf(".")
  return dot < 0 ? sessionId : sessionId.substring(0, dot)
}
