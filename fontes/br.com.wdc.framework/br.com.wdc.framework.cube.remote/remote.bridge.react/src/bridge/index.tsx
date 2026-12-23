import React from "react"
import { type BridgeOptions, ScopeCoordinator } from "./ScopeCoordinator"
import { BROWSER_VSID } from "./constants"
import { type IViewFactory, ReactViews, type ViewComponent } from "./ReactViews"

export { BROWSER_VID, OUTDATED_MESSAGE } from "./constants"
export type { BridgeOptions } from "./ScopeCoordinator"
export type { BrowserAlert, BrowserScope } from "./types"
export type { ViewComponent, ViewProps } from "./ReactViews"
export { ViewBinding } from "./ViewBinding"

let privateApp: ScopeCoordinator
let views: ReactViews

const publicApp = new (class {
  configure(syncNamespace: string, options?: BridgeOptions) {
    privateApp = new ScopeCoordinator(syncNamespace, options)
    views = new ReactViews(privateApp)
  }

  getBaseUrl() {
    return privateApp.baseWebSocketUtl
  }

  getScope<T>(vsid: string) {
    const viewBinding = privateApp.viewMap.get(vsid)
    return viewBinding ? (viewBinding.getValues() as T) : ({} as T)
  }

  /**
   * Whether the page stopped — the host refused its version, another tab took its session over, or it can't be
   * secured: the browser view's alert is the bridge's own text, and its OK reloads the page.
   */
  isStopped() {
    return privateApp.outdated
  }

  connect() {
    privateApp.connect()
  }

  submit(vsid: string, eventId: number) {
    privateApp.submit(vsid, eventId)
  }

  submitSilent(vsid: string, eventId: number) {
    privateApp.submitSilent(vsid, eventId)
  }

  /** A value that goes out ciphered with the key of the connection it goes on (a password). */
  setSecretFormField(vsid: string, fieldName: string, fieldValue: string) {
    privateApp.setSecretFormField(vsid, fieldName, fieldValue)
  }

  setFormField(vsid: string, fieldName: string, fieldValue: unknown) {
    privateApp.setFormField(vsid, fieldName, fieldValue)
  }

  registerView(viewId: string, factory: IViewFactory) {
    views.registerView(viewId, factory)
  }

  registerComponent(Component: ViewComponent) {
    views.registerView(Component.VIEW_ID, (vsid, props) => <Component vsid={vsid} {...props} />)
  }

  registerComponents(...components: ViewComponent[]) {
    for (const Component of components) {
      this.registerComponent(Component)
    }
  }

  createView(vsid: string | null | undefined, props?: Record<string, unknown>) {
    if (!vsid) {
      return null
    }
    return views.createView(vsid, props)
  }

  createBrowserView() {
    return views.createView(BROWSER_VSID)
  }

  bindView<T>(vsid: string) {
    return views.bindView<T>(vsid)
  }

  onStart() {
    privateApp.onStart()
  }

  onStop() {
    privateApp.onStop()
  }
})()

export default publicApp
