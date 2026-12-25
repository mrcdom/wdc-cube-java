import React from "react"
import type { ScopeCoordinator } from "wdc-cube-java-remote-bridge"

/** Draws the view of a vsid, of the component registered for its vid. */
export type IViewFactory = (vsid: string, props: Record<string, unknown>) => React.ReactNode

export type ViewProps = {
  vsid: string
  className?: string
  style?: React.CSSProperties
}

export type ViewComponent = React.ComponentType<ViewProps> & { VIEW_ID: string }

/**
 * The React side of the bridge: the components registered for each vid, and the binding of a function component to
 * the scope it draws. The coordinator knows no React: it keeps the scopes, and calls each one's `forceUpdate`, which
 * the binding sets to draw the component again.
 */
export class ReactViews {
  private readonly viewFactory = new Map<string, IViewFactory>()

  constructor(private readonly app: ScopeCoordinator) {}

  registerView(viewId: string, factory: IViewFactory) {
    this.viewFactory.set(viewId, factory)
  }

  /** The view of a vsid, drawn by the component registered for its vid; its scope is made empty if none came yet. */
  createView(vsid: string, props?: Record<string, unknown>) {
    const vid = vsid.split(/:/g)[0]
    const viewCreator = this.viewFactory.get(vid)
    if (!viewCreator) {
      throw new Error(`No view registered for viewId: "${vid}"`)
    }
    this.app.viewBinding(vsid)
    return viewCreator(vsid, props ?? {})
  }

  /**
   * Binds the calling function component to the scope of a vsid: a new scope draws it again. A view the host released
   * has no scope: drawing it is a bug of the parent, which drew a view its scope no longer names.
   */
  bindView<T>(vsid: string) {
    const viewBinding = this.app.findView(vsid)
    if (!viewBinding) {
      throw new Error(`No scope for the view ${vsid}: the host released it`)
    }

    const [, setUpdateCount] = React.useState(0) // NOSONAR: bindView is called from function components only
    viewBinding.forceUpdate = () => setUpdateCount((count) => count + 1)

    React.useEffect(() => {
      // NOSONAR: bindView is called from function components only
      this.app.viewGarbageCollector.mount(vsid)
      return () => this.app.viewGarbageCollector.unmount(vsid)
    }, [])

    return { scope: viewBinding.getScope() as T, viewBinding }
  }
}
