import type { ScopeCoordinator } from "./ScopeCoordinator"
import type { BrowserScope } from "./types"
import { BROWSER_VSID } from "./constants"

export class ReconnectController {
  app: ScopeCoordinator
  count = 0
  reconnectHandler = 0
  delay = 0
  cause: unknown

  constructor(app: ScopeCoordinator) {
    this.app = app
  }

  /** The session's WebSocket address; read when a connection opens, once the session id is known. */
  get url() {
    return this.app.getBaseWebSocketUrl() + "/dispatcher/" + this.app.id
  }

  close() {
    clearInterval(this.reconnectHandler)
    this.reconnectHandler = 0
  }

  reconnect(cause: unknown) {
    const app = this.app

    this.count++
    this.delay = Math.min(2000 * this.count, 120000)
    this.cause = cause

    {
      const bvView = app.viewMap.get(BROWSER_VSID)
      if (bvView) {
        const bvScope = bvView.getValues() as BrowserScope
        bvScope.error = {
          cause: this.cause,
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

    const bvScope = bvView.getValues() as BrowserScope
    bvScope.error = {
      cause: this.cause,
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

  /**
   * A connection is open: the countdown stops and the attempt is no longer shown, but the count stays, so a session
   * the host closes again right away (1011) is tried again after a longer wait. Only an answer after the handshake
   * starts the count over (`reset`).
   */
  pause() {
    const browserView = this.app.viewMap.get(BROWSER_VSID)
    if (browserView) {
      const browserScope = browserView.getValues()
      browserScope.error = undefined
      browserView.setValues(browserScope)
    }
    this.delay = 0
    clearInterval(this.reconnectHandler)
    this.reconnectHandler = 0
  }

  /** The host answered on this connection: the session works, and the count of attempts starts over. */
  reset() {
    const app = this.app
    const browserView = app.viewMap.get(BROWSER_VSID)
    if (browserView) {
      const browserScope = browserView.getValues()
      browserScope.error = undefined
      browserView.setValues(browserScope)
    }

    this.count = 0
    this.delay = 0
    this.cause = null

    clearInterval(this.reconnectHandler)
    this.reconnectHandler = 0
  }

  checkNow() {
    this.delay = 0
    this.check()
  }
}
