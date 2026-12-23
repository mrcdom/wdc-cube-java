import React from "react"
import { type BridgeOptions, BROWSER_VSID, ScopeCoordinator } from "wdc-cube-remote-bridge"
import { type IViewFactory, ReactViews, type ViewComponent } from "./ReactViews"

let privateApp: ScopeCoordinator
let views: ReactViews

/** The bridge's public API: what a React shell and its views use to draw scopes and send events. */
const publicApp = new (class {
  /**
   * Makes the page's bridge, before anything else uses it: the prefix of the keys this page keeps in the browser's
   * storage, apart from another page's on the same origin (`''` by default), and the alerts in the user's language, or
   * the channel's cryptography ({@link BridgeOptions}).
   */
  configure(storageNamespace = "", options?: BridgeOptions) {
    privateApp = new ScopeCoordinator(storageNamespace, options)
    views = new ReactViews(privateApp)
  }

  getBaseUrl() {
    return privateApp.baseWebSocketUrl
  }

  getScope<T>(vsid: string) {
    const viewBinding = privateApp.viewMap.get(vsid)
    return viewBinding ? (viewBinding.getScope() as T) : ({} as T)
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
