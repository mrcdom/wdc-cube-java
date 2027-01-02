# remote.bridge.solid

The Solid side of the **Remote Cube MVP** bridge (npm package `wdc-cube-java-remote-bridge-solid`): the components registered for each view id, the binding of a component to its view's scope, and a small API (`bridge`, the default export) for UI components to draw scopes and send events. The protocol itself — the session, the handshake, the WebSocket, the scopes, the storage — is [`remote.bridge.typescript`](../remote.bridge.typescript/README.md) (`wdc-cube-java-remote-bridge`), which knows no Solid; this package depends on it (`file:../remote.bridge.typescript`) and re-exports what a Solid shell needs from it, so that the shell imports a single package. Its API has the method names of the React side's ([`remote.bridge.react`](../remote.bridge.react/README.md)), so a view contract generated for one works with the other.

Written for Solid 2 (`solid-js` ^2.0.5, a peer dependency). It holds no JSX and uses nothing of `@solidjs/web`: the shell compiles its own views.

> `packaging=pom` module — contains only TypeScript source code; it produces no JAR.

## Structure

```
src/
  index.ts            # Public entry: bridge, BrowserEmitter, IViewFactory, ViewProps, and what a shell needs from
                      # the protocol (BROWSER_VID, BROWSER_VSID, EmitterClass, StateOf, ViewBinding, BrowserScope…)
  Bridge.ts           # The bridge API: configure, register, createView, bindView, submit, setFormField…
  SolidViews.ts       # Components registered per vid, createView, bindView: a store per scope, and the view's
                      # entering and leaving the screen told to the coordinator's collector
test/
  solidViews.test.ts  # A patch draws again only what reads the field it changed; a whole scope replaces it; a vsid drawn
                      # twice; a released view can't be bound; one released on screen goes when it leaves it
  conformance.test.ts # client/13-scope-patch.json run with Solid views on screen
```

## Integration with a Solid Shell

```tsx
import bridge, { BrowserEmitter, type ViewProps } from "wdc-cube-java-remote-bridge-solid"
import { CartEmitter } from "@root/generated/contract/presenter/restricted/cart/CartScope"
import { For } from "solid-js"

// A view: `scope` is its state (CartState), read field by field; `send` its emitter, bound to the view
function CartView(props: ViewProps) {
  const { scope, send } = bridge.bindView(props, CartEmitter)
  return (
    <section>
      <h1>{scope.title}</h1> {/* drawn again only when title changes */}
      {bridge.createView(scope.summaryViewId)} {/* a child view: a new vsid makes a new view */}
      <For each={scope.rowsViewIds}>{(vsid) => bridge.createView(vsid)}</For> {/* rows */}
      <button onClick={() => send.onBuy()}>Buy</button>
    </section>
  )
}

// How the bridge is made, before its first use: the namespace isolates this shell's client storage keys ('' by default)
bridge.configure("~sp:") // optional 2nd argument: { outdatedMessage, takenOverMessage, insecureMessage } — the alerts
bridge.register(BrowserEmitter, BrowserView)
bridge.register(CartEmitter, CartView)
```

`bridge.register(Emitter, View)` registers a view under its scope's emitter: the generated class whose `CLASS_ID` names the scope's views and whose `state` (a type, no value) is the scope's state. A scope with no generated contract registers under its view id (`bridge.register(viewId, View)`); the browser's view has `BrowserEmitter`, with its alert's OK.

`bridge.bindView(props, Emitter)` gives the view's scope as a **store**, and the emitter bound to the view (`bridge.bindView<T>(vsid)` gives the store alone): the coordinator changes the scope in place and calls the binding's one `forceUpdate`, and the store is reconciled with a copy of the scope then, so a patch that changes one field draws again only what reads that field (deeper too: a struct whose one field changed notifies only that field's readers). Every component bound to the same vsid reads the same store, so a view drawn in two places follows its scope in both. The store is a copy: what the view writes into it never reaches the scope the coordinator keeps.

The view is on screen from `bindView` until its component is disposed (`onCleanup`), counted per vsid: a view drawn in two places leaves the screen when the last one goes. A view the host released has no scope: binding it throws, since its parent drew a view its own scope no longer names. The browser's view (`createBrowserView()`, `BROWSER_VSID`) is never dropped. `bridge.isStopped()` tells a view that the browser view's alert is the bridge's own (the page stopped).

`bridge.createView(vsid)` draws the component registered for the vsid's vid; called in JSX with the vsid read from the scope, a new vsid makes a new view and the same one keeps the view it has. It gives nothing for no vsid.

The bridge is made on its first use, not on import or `configure`: a module that imports it does nothing where there is no browser, and a `configure` after the first use throws.

## Views that come on demand

A page with many screens can bring each module's views in a script of their own. Register a component that loads itself, under the scope's id alone: `CartScope.id.ts`, beside the emitter's file, imports nothing, so the emitter comes with the view ([ADR 0171](../../../../docs/adr/0171-the-contract-gives-each-scopes-id-apart-from-its-emitter.md)).

```tsx
import { type Component, Loading, lazy } from "solid-js"
import bridge, { type ViewProps } from "wdc-cube-java-remote-bridge-solid"
import { CartId } from "@root/generated/contract/presenter/restricted/cart/CartScope.id"

function onDemand(load: () => Promise<Component<ViewProps>>): Component<ViewProps> {
  const View = lazy(async () => {
    try {
      return { default: await load() }
    } catch (error) {
      console.error("A screen did not come", error)
      return { default: () => <ScreenNotLoaded /> } // the page's own: it offers to reload
    }
  })
  return (props) => (
    <Loading fallback={<progress />}>
      <View {...props} />
    </Loading>
  )
}

bridge.register(CartId, onDemand(async () => (await import("./views/cart")).CartView))
```

- **While the script comes**, the bridge keeps the scope and applies the host's changes to it. The view starts from its latest state.
- **When the script does not come** (the connection failed, or a new version of the page took the file away), the bridge does nothing about it. The page answers, as `ScreenNotLoaded` does above.

## Testing a shell's views

A view is easiest to test as a pure component: it takes its state and its events as props, and a one-line binding, the only place that knows the bridge, is what the shell registers. A test then draws the pure component over a literal state and records what it sends, with no bridge, no host and no socket.

```tsx
import bridge, { type ViewProps } from "wdc-cube-java-remote-bridge-solid"
import { CartEmitter, type CartState } from "@root/generated/contract/presenter/restricted/cart/CartScope"

// The view: its generated state and the events it sends, a Pick of the emitter's methods
type CartEvents = Pick<CartEmitter, "onBuy">

export function Cart(props: { scope: CartState; send: CartEvents }) {
  return (
    <section>
      <h1>{props.scope.title}</h1>
      <button onClick={() => props.send.onBuy()}>Buy</button>
    </section>
  )
}

// The binding the shell registers
export function CartView(props: ViewProps) {
  const { scope, send } = bridge.bindView(props, CartEmitter)
  return <Cart scope={scope} send={send} />
}
```

```tsx
// cart.test.tsx (Vitest with a DOM environment, e.g. happy-dom)
import { render } from "@solidjs/web"

test("Buy sends onBuy", () => {
  const sent: string[] = []
  const scope = { title: "Your cart" } as CartState
  render(() => <Cart scope={scope} send={{ onBuy: () => sent.push("onBuy") }} />, document.body)

  document.querySelector("button")!.click()
  expect(sent).toEqual(["onBuy"])
})
```

The state is the generated type, so a test that sets a field the scope no longer has, or forgets one it gained, fails to type-check. What the binding adds (the store, the emitter's form data and ciphering) is the bridge's, and the bridge's own tests cover it, over the conformance fixtures.

## Consuming it from sources

An application that takes the bridge from its sources aliases the two packages to their entries — `wdc-cube-java-remote-bridge` → `../remote.bridge.typescript/src/index.ts`, `wdc-cube-java-remote-bridge-solid` → `src/index.ts` — and gives this package's imports (`solid-js`, the protocol's `@noble/*`) its own resolution: `solid-js` must be the application's one copy, and the protocol's dependencies come from `remote.bridge.typescript/node_modules` (the workspace's install fills it). Its Solid compiler handles the application's JSX; this package has none.

## Tests

The package links the protocol's (`workspace:*`); the workspace's install fills both.

```bash
pnpm install
pnpm test       # Vitest, Solid's reactive core with no DOM (the client build: under Node, solid-js resolves to its server one)
```
