import React from "react"
import type { ViewBinding } from "wdc-cube-java-remote-bridge"
import app from "./Bridge"
import type { ViewProps } from "./ReactViews"

const ZERO_DEPS: React.DependencyList = []

/** A view as a class: `FC` turns it into the function component registered under the scope's view id. */
export abstract class BaseViewClass<P extends ViewProps, S> {
  vsid!: string
  scope!: S
  viewBinding!: ViewBinding
  initialized!: boolean

  abstract render(props: P, initial?: boolean): React.ReactNode

  protected forceUpdate() {
    this.viewBinding.forceUpdate()
  }

  static FC<P extends ViewProps, S>(ctor: new (props: P) => BaseViewClass<P, S>, viewId: string) {
    const memoFactory = (props: P) => new ctor(props)
    View.VIEW_ID = viewId
    return View

    function View(props: P) {
      const memo = React.useMemo(() => memoFactory(props), ZERO_DEPS)

      const { scope, viewBinding } = app.bindView<S>(props.vsid)
      memo.vsid = props.vsid
      memo.scope = scope
      memo.viewBinding = viewBinding

      if (memo.initialized) {
        return memo.render(props, false)
      }

      memo.initialized = true
      return memo.render(props, true)
    }
  }
}

/** A piece of a view as a class, with no scope of its own. */
export abstract class BasePanelClass<P> {
  initialized!: boolean

  abstract render(props: P, initial?: boolean): React.ReactNode

  static FC<P>(ctor: new (props: P) => BasePanelClass<P>) {
    const memoFactory = (props: P) => new ctor(props)
    return Panel

    function Panel(props: P) {
      const memo = React.useMemo(() => memoFactory(props), ZERO_DEPS)

      if (memo.initialized) {
        return memo.render(props, false)
      }

      memo.initialized = true
      return memo.render(props, true)
    }
  }
}
