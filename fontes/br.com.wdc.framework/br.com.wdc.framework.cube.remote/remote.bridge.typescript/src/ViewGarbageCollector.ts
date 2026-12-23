import type { ScopeCoordinator } from "./ScopeCoordinator"
import { BROWSER_VSID } from "./constants"

/**
 * Drops the bindings of the views the server let go of. The server says which it released (`releasedViews`, in any
 * message) and, once after a reconnection or in the answer that starts a session made again, which it still has
 * (`activeViews`). A view on screen when it is released is dropped as soon as it leaves the screen; one the server sends
 * again (a session made anew hands out the ids of the one before) is alive, whatever the server said before.
 */
export class ViewGarbageCollector {
  private readonly app: ScopeCoordinator
  /** The views on screen now. */
  private readonly mountedViews = new Set<string>()
  /** The views the server let go of that were still on screen: dropped when they leave it. */
  private readonly releasedByServer = new Set<string>()

  constructor(app: ScopeCoordinator) {
    this.app = app
  }

  /** The view is on screen. */
  mount(vsid: string) {
    this.mountedViews.add(vsid)
  }

  /** The view left the screen: dropped now if the server let go of it meanwhile. The browser's view is never dropped. */
  unmount(vsid: string) {
    if (vsid === BROWSER_VSID) {
      return
    }
    this.mountedViews.delete(vsid)
    if (this.releasedByServer.delete(vsid)) {
      this.app.viewMap.delete(vsid)
    }
  }

  /**
   * The server let go of these views (`releasedViews`): each one is dropped now, or as soon as it leaves the screen. The
   * browser's view is never dropped.
   */
  released(vsids: string[]) {
    for (const vsid of vsids) {
      if (vsid === BROWSER_VSID) {
        continue // the browser's view is the page's own: it lives as long as the page
      }
      if (this.mountedViews.has(vsid)) {
        this.releasedByServer.add(vsid)
      } else {
        this.app.viewMap.delete(vsid)
      }
    }
  }

  /**
   * The views the server still has (`activeViews`). A view it does not list was released while the socket was down, its
   * `releasedViews` lost with that socket, or belonged to the session before the one made again: it is released now.
   */
  active(vsids: string[]) {
    const alive = new Set(vsids)
    this.released([...this.app.viewMap.keys()].filter((vsid) => !alive.has(vsid)))
  }

  /** The server sent this view: it is alive, whatever it said before. */
  sent(vsid: string) {
    this.releasedByServer.delete(vsid)
  }
}
