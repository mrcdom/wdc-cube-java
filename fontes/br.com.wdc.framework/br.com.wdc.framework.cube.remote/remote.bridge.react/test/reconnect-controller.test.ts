/** What the reconnection does to the browser view's scope. */
import { afterEach, expect, test, vi } from "vitest"

import { BROWSER_VSID } from "@/bridge/constants"
import { ScopeCoordinator } from "@/bridge/ScopeCoordinator"

const apps: ScopeCoordinator[] = []

afterEach(() => {
  for (const app of apps.splice(0)) {
    app.reconnectController.close()
  }
})

function browserWithAnAttempt() {
  const app = new ScopeCoordinator("~rc:")
  apps.push(app)
  const browser = app.viewMap.get(BROWSER_VSID)!
  browser.setValues({ contentViewId: "aaaaaaaaaaaa:1", error: { cause: null, numAttempt: 1, delay: 0 } })
  const redraw = vi.fn()
  browser.forceUpdate = redraw
  return { app, browser, redraw }
}

test.each(["pause", "reset"] as const)("%s takes the attempt away and keeps the rest of the browser scope", (step) => {
  const { app, browser, redraw } = browserWithAnAttempt()

  app.reconnectController[step]()

  expect(browser.getValues()).toEqual({ contentViewId: "aaaaaaaaaaaa:1" })
  expect(redraw).toHaveBeenCalledTimes(1)
})

test("with no attempt shown, nothing is drawn again", () => {
  const { app, browser, redraw } = browserWithAnAttempt()
  app.reconnectController.reset()
  redraw.mockClear()

  app.reconnectController.pause()

  expect(browser.getValues()).toEqual({ contentViewId: "aaaaaaaaaaaa:1" })
  expect(redraw).not.toHaveBeenCalled()
})
