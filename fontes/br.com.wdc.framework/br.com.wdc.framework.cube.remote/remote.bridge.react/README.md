# remote.bridge.react

The React side of the **Remote Cube MVP** bridge (npm package `wdc-cube-java-remote-bridge-react`): the components registered for each view id, the hook that binds a function component to its view's scope, and a small API (`bridge`, the default export) for UI components to draw scopes and send events. The protocol itself — the session, the handshake, the WebSocket, the scopes, the storage — is [`remote.bridge.typescript`](../remote.bridge.typescript/README.md) (`wdc-cube-java-remote-bridge`), which knows no React; this package depends on it (`file:../remote.bridge.typescript`) and re-exports what a React shell needs from it, so that the shell imports a single package.

Consumed by `remote.shell.react` (WDC Store application) and any other React shell on the same protocol.

> `packaging=pom` module — contains only TypeScript/React source code; it produces no JAR.

## Structure

```
src/
  index.tsx           # Public entry: bridge, IViewFactory, ViewComponent, ViewProps, BaseViewClass, BasePanelClass,
                      # and what a shell needs from the protocol (BROWSER_VID, ON_ALERT_OK, ViewBinding, BrowserScope…)
  Bridge.tsx          # The bridge API: configure, registerComponents, createView, bindView, submit, setFormField…
  ReactViews.ts       # Components registered per vid, createView, bindView (hooks): the scope, and the view's
                      # entering and leaving the screen told to the coordinator's collector
  ViewClasses.tsx     # BaseViewClass and BasePanelClass: a view, or a piece of one, as a class
test/
  reactViews.test.ts  # A released view can't be bound; one released on screen goes when it leaves it
```

## Integration with a React Shell

```tsx
import bridge, { BaseViewClass, type ViewProps } from "wdc-cube-java-remote-bridge-react"

// How the bridge is made, before its first use: the namespace isolates this shell's client storage keys ('' by default)
bridge.configure("~rr:") // optional 2nd argument: { outdatedMessage, takenOverMessage, insecureMessage } — the alerts
bridge.registerComponents(BrowserView, LoginView, CartView /* , ... the shell's view components */)

// In a view component (registered under the scope's CLASS_ID; vsid is its instance id), firing event 1 of the login:
bridge.setFormField(vsid, "p.userName", userName)
bridge.setSecretFormField(vsid, "p.password", password) // ciphered when its request goes out
bridge.submit(vsid, 1)
```

The bridge is made on its first use, not on import or `configure`: a module that imports it does nothing where there is no browser, and a `configure` after the first use throws. Each registered component is wrapped in `React.memo`: a parent drawn again does not draw its children again, since each view draws itself when its own scope arrives.

`bridge.bindView(vsid)` (which `BaseViewClass` calls) binds the calling function component to the scope of its view and draws it again when a new scope arrives. A view the host released has no scope: binding it throws, since its parent drew a view its own scope no longer names. `bridge.isStopped()` tells a view that the browser view's alert is the bridge's own (the page stopped).

## Tests

The package links the protocol's (`file:../remote.bridge.typescript`): install that one first.

```bash
(cd ../remote.bridge.typescript && npm ci)
npm ci
npm test        # Vitest, with React's hooks stood in for
```

An application that takes the bridge from its sources (aliases to `src/index.tsx` and to the protocol's `src/index.ts`, as the WDC Store's React shell does) gives this package's imports (`react`, `wdc-cube-java-remote-bridge`) its own aliases.
