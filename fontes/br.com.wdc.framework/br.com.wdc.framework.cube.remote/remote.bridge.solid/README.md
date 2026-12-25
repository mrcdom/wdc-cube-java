# remote.bridge.solid

The Solid side of the **Remote Cube MVP** bridge (npm package `wdc-cube-java-remote-bridge-solid`): the components registered for each view id, the binding of a component to its view's scope, and a small API (`bridge`, the default export) for UI components to draw scopes and send events. The protocol itself — the session, the handshake, the WebSocket, the scopes, the storage — is [`remote.bridge.typescript`](../remote.bridge.typescript/README.md) (`wdc-cube-java-remote-bridge`), which knows no Solid; this package depends on it (`file:../remote.bridge.typescript`) and re-exports what a Solid shell needs from it, so that the shell imports a single package. Its API has the method names of the React side's ([`remote.bridge.react`](../remote.bridge.react/README.md)), so a view contract generated for one works with the other.

Written for Solid 2 (`solid-js` ^2.0.5, a peer dependency). It holds no JSX and uses nothing of `@solidjs/web`: the shell compiles its own views.

> `packaging=pom` module — contains only TypeScript source code; it produces no JAR.

## Structure

```
src/
  index.ts            # Public entry: bridge, IViewFactory, ViewComponent, ViewProps, and what a shell needs from the
                      # protocol (BROWSER_VID, BROWSER_VSID, ON_ALERT_OK, ViewBinding, BrowserScope…)
  Bridge.ts           # The bridge API: configure, registerComponents, createView, bindView, submit, setFormField…
  SolidViews.ts       # Components registered per vid, createView, bindView: a store per scope, and the view's
                      # entering and leaving the screen told to the coordinator's collector
test/
  solidViews.test.ts  # A patch draws again only what reads the field it changed; a whole scope replaces it; a vsid drawn
                      # twice; a released view can't be bound; one released on screen goes when it leaves it
  conformance.test.ts # client/13-scope-patch.json run with Solid views on screen
```

## Integration with a Solid Shell

```tsx
import bridge, { type ViewComponent, type ViewProps } from "wdc-cube-java-remote-bridge-solid"
import { For } from "solid-js"

// How the bridge is made, before its first use: the namespace isolates this shell's client storage keys ('' by default)
bridge.configure("~sp:") // optional 2nd argument: { outdatedMessage, takenOverMessage, insecureMessage } — the alerts
bridge.registerComponents(BrowserView, CartView, CartItemView /* , ... the shell's view components */)

// A view: registered under its scope's CLASS_ID (VIEW_ID), drawn with its vsid
const CartView: ViewComponent = Object.assign(
  (props: ViewProps) => {
    const { scope } = bridge.bindView<CartState>(props.vsid)
    const send = new CartEmitter(props) // reads props.vsid at each send
    return (
      <section>
        <h1>{scope.title}</h1>                                       {/* drawn again only when title changes */}
        {bridge.createView(scope.summaryViewId)}                     {/* a child view: a new vsid makes a new view */}
        <For each={scope.rowsViewIds}>{(vsid) => bridge.createView(vsid)}</For>  {/* rows */}
        <button onClick={() => send.onBuy()}>Buy</button>
      </section>
    )
  },
  { VIEW_ID: CartEmitter.CLASS_ID },
)
```

`bridge.bindView(vsid)` gives the view's scope as a **store**: the coordinator changes the scope in place and calls the binding's one `forceUpdate`, and the store is reconciled with a copy of the scope then, so a patch that changes one field draws again only what reads that field (deeper too: a struct whose one field changed notifies only that field's readers). Every component bound to the same vsid reads the same store, so a view drawn in two places follows its scope in both. The store is a copy: what the view writes into it never reaches the scope the coordinator keeps.

The view is on screen from `bindView` until its component is disposed (`onCleanup`), counted per vsid: a view drawn in two places leaves the screen when the last one goes. A view the host released has no scope: binding it throws, since its parent drew a view its own scope no longer names. The browser's view (`createBrowserView()`, `BROWSER_VSID`) is never dropped. `bridge.isStopped()` tells a view that the browser view's alert is the bridge's own (the page stopped).

`bridge.createView(vsid)` draws the component registered for the vsid's vid; called in JSX with the vsid read from the scope, a new vsid makes a new view and the same one keeps the view it has. It gives nothing for no vsid.

The bridge is made on its first use, not on import or `configure`: a module that imports it does nothing where there is no browser, and a `configure` after the first use throws.

## Consuming it from sources

An application that takes the bridge from its sources aliases the two packages to their entries — `wdc-cube-java-remote-bridge` → `../remote.bridge.typescript/src/index.ts`, `wdc-cube-java-remote-bridge-solid` → `src/index.ts` — and gives this package's imports (`solid-js`, the protocol's `@noble/*`) its own resolution: `solid-js` must be the application's one copy, and the protocol's dependencies come from `remote.bridge.typescript/node_modules` (`npm ci` there first). Its Solid compiler handles the application's JSX; this package has none.

## Tests

The package links the protocol's (`file:../remote.bridge.typescript`): install that one first.

```bash
(cd ../remote.bridge.typescript && npm ci)
npm ci
npm test        # Vitest, Solid's reactive core with no DOM (the client build: under Node, solid-js resolves to its server one)
```
