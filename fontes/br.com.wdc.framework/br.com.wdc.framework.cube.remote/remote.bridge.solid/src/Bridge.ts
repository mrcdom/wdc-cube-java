import { type BridgeOptions, BROWSER_VSID, ScopeCoordinator } from "wdc-cube-java-remote-bridge"
import { type IViewFactory, SolidViews, type ViewComponent, componentFactory } from "./SolidViews"

let instance: { coordinator: ScopeCoordinator; views: SolidViews } | null = null
let configuration: { storageNamespace: string; options: BridgeOptions } = { storageNamespace: "", options: {} }

/**
 * The page's coordinator and view registry, made on first use from what {@link publicApp.configure} gave: importing
 * the package does nothing (it can be imported where there is no browser, as in server rendering or tests).
 */
function state() {
  if (!instance) {
    const coordinator = new ScopeCoordinator(configuration.storageNamespace, configuration.options)
    instance = { coordinator, views: new SolidViews(coordinator) }
  }
  return instance
}

const coordinator = () => state().coordinator
const views = () => state().views

/** The bridge's public API: what a Solid shell and its views use to draw scopes and send events. */
const publicApp = new (class {
  /**
   * How the page's bridge is made, before anything else uses it: the prefix of the keys this page keeps in the
   * browser's storage, apart from another page's on the same origin (`''` by default), and the alerts in the user's
   * language, or the channel's cryptography ({@link BridgeOptions}). The bridge is made when it is first used: a later
   * call throws.
   */
  configure(storageNamespace = "", options: BridgeOptions = {}) {
    if (instance) {
      throw new Error("The bridge is configured before it is first used")
    }
    configuration = { storageNamespace, options }
  }

  getBaseUrl() {
    return coordinator().baseWebSocketUrl
  }

  getScope<T>(vsid: string) {
    const viewBinding = coordinator().viewMap.get(vsid)
    return viewBinding ? (viewBinding.getScope() as T) : ({} as T)
  }

  /**
   * Whether the page stopped — the host refused its version, another tab took its session over, or it can't be
   * secured: the browser view's alert is the bridge's own text, and its OK reloads the page.
   */
  isStopped() {
    return coordinator().outdated
  }

  connect() {
    coordinator().connect()
  }

  submit(vsid: string, eventId: number) {
    coordinator().submit(vsid, eventId)
  }

  submitSilent(vsid: string, eventId: number) {
    coordinator().submitSilent(vsid, eventId)
  }

  /** A value that goes out ciphered with the key of the connection it goes on (a password). */
  setSecretFormField(vsid: string, fieldName: string, fieldValue: string) {
    coordinator().setSecretFormField(vsid, fieldName, fieldValue)
  }

  setFormField(vsid: string, fieldName: string, fieldValue: unknown) {
    coordinator().setFormField(vsid, fieldName, fieldValue)
  }

  registerView(viewId: string, factory: IViewFactory) {
    views().registerView(viewId, factory)
  }

  registerComponent(Component: ViewComponent) {
    views().registerView(Component.VIEW_ID, componentFactory(Component))
  }

  registerComponents(...components: ViewComponent[]) {
    for (const Component of components) {
      this.registerComponent(Component)
    }
  }

  /**
   * The view of a vsid, or nothing for none. Called in JSX with the vsid read from the scope
   * (`{bridge.createView(scope.bodyViewId)}`): a new vsid makes a new view, and the same one keeps the view it has.
   */
  createView(vsid: string | null | undefined, props?: Record<string, unknown>) {
    if (!vsid) {
      return null
    }
    return views().createView(vsid, props)
  }

  createBrowserView() {
    return views().createView(BROWSER_VSID)
  }

  /** Binds the calling component to its view's scope: a store read field by field ({@link SolidViews.bindView}). */
  bindView<T>(vsid: string) {
    return views().bindView<T>(vsid)
  }

  onStart() {
    coordinator().onStart()
  }

  onStop() {
    coordinator().onStop()
  }
})()

export default publicApp
