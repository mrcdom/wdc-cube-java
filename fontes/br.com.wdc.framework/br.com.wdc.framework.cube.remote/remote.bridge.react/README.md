# remote.bridge.react

The React side of the **Remote Cube MVP** bridge (npm package `wdc-cube-java-remote-bridge-react`): the components registered for each view id, the hook that binds a function component to its view's scope, and a small API (`bridge`, the default export) for UI components to draw scopes and send events. The protocol itself — the session, the handshake, the WebSocket, the scopes, the storage — is [`remote.bridge.typescript`](../remote.bridge.typescript/README.md) (`wdc-cube-java-remote-bridge`), which knows no React; this package depends on it (`file:../remote.bridge.typescript`) and re-exports what a React shell needs from it, so that the shell imports a single package.

Consumed by `remote.shell.react` (WDC Store application) and any other React shell on the same protocol.

> `packaging=pom` module — contains only TypeScript/React source code; it produces no JAR.

## Structure

```
src/
  index.tsx           # Public entry: bridge, BrowserEmitter, IViewFactory, ViewProps, BaseViewClass, BasePanelClass,
                      # and what a shell needs from the protocol (BROWSER_VID, EmitterClass, StateOf, ViewBinding…)
  Bridge.tsx          # The bridge API: configure, register, createView, bindView, submit, setFormField…
  ReactViews.ts       # Components registered per vid, createView, bindView (hooks): the scope, and the view's
                      # entering and leaving the screen told to the coordinator's collector
  ViewClasses.tsx     # BaseViewClass and BasePanelClass: a view, or a piece of one, as a class
test/
  reactViews.test.ts  # A released view can't be bound; one released on screen goes when it leaves it; a view class
                      # gets its state and its emitter
```

## Integration with a React Shell

```tsx
import bridge, { BaseViewClass, BrowserEmitter, type ViewProps } from "wdc-cube-java-remote-bridge-react"
import { CartEmitter, CartItemEmitter } from "@root/generated/contract/presenter/restricted/cart/CartScope"

// A view as a class: `scope` is the emitter's state (CartState), `send` the emitter, bound to the view
export default class CartView extends BaseViewClass<CartEmitter> {
  override render() {
    return <button onClick={() => this.send.onBuy()}>{this.scope.total}</button>
  }
}

// Or as a function component
function CartItemView(props: ViewProps) {
  const { scope, send } = bridge.bindView(props, CartItemEmitter)
  return <button onClick={() => send.onRemove()}>{scope.name}</button>
}

// How the bridge is made, before its first use: the namespace isolates this shell's client storage keys ('' by default)
bridge.configure("~rr:") // optional 2nd argument: { outdatedMessage, takenOverMessage, insecureMessage } — the alerts
bridge.register(BrowserEmitter, BrowserView)
bridge.register(CartEmitter, CartView)
bridge.register(CartItemEmitter, CartItemView)
```

The bridge is made on its first use, not on import or `configure`: a module that imports it does nothing where there is no browser, and a `configure` after the first use throws.

`bridge.register(Emitter, View)` registers a view under its scope's emitter: the generated class whose `CLASS_ID` names the scope's views and whose `state` (a type, no value) is the scope's state. A view class registered under another scope's emitter does not compile. A scope with no generated contract registers under its view id (`bridge.register(viewId, View)`); the browser's view has `BrowserEmitter`, with its alert's OK. Each view is wrapped in `React.memo`: a parent drawn again does not draw its children again, since each view draws itself when its own scope arrives.

`bridge.bindView(props, Emitter)` binds the calling function component to the scope of its view and draws it again when a new scope arrives; it gives the scope's state and the emitter, made once for the view (`bridge.bindView<T>(vsid)` gives the scope alone). A `BaseViewClass` is bound the same way, with the emitter it is registered under. A view the host released has no scope: binding it throws, since its parent drew a view its own scope no longer names. `bridge.isStopped()` tells a view that the browser view's alert is the bridge's own (the page stopped).

### Views that come on demand

A page with many screens can bring each module's views in a script of their own. Register a `React.lazy` component inside a `Suspense`, under the scope's id alone: `CartScope.id.ts`, beside the emitter's file, imports nothing, so the emitter comes with the view ([ADR 0171](../../../../docs/adr/0171-the-contract-gives-each-scopes-id-apart-from-its-emitter.md)).

```tsx
import { CartId } from "@root/generated/contract/presenter/restricted/cart/CartScope.id"

const Cart = React.lazy(async () => ({ default: (await import("./views/cart")).CartView }))

bridge.register(CartId, (props: ViewProps) => (
  <React.Suspense fallback={<progress />}>
    <Cart {...props} />
  </React.Suspense>
))
```

- **While the script comes**, the bridge keeps the scope and applies the host's changes to it. The view starts from its latest state.
- **When the script does not come** (the connection failed, or a new version of the page took the file away), `React.lazy` throws. The page answers with an error boundary of its own, or by catching the failed `import`.
- **The view is a function component.** A `BaseViewClass` is bound when it is registered under its emitter, so it comes with the page.

## Tests

The package links the protocol's (`workspace:*`); the workspace's install fills both.

```bash
pnpm install
pnpm test       # Vitest, with React's hooks stood in for
```

An application that takes the bridge from its sources (aliases to `src/index.tsx` and to the protocol's `src/index.ts`, as the WDC Store's React shell does) gives this package's imports (`react`, `wdc-cube-java-remote-bridge`) its own aliases.
