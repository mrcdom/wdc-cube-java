# 0099. The TypeScript bridge has a Solid side, and its packages are named for this port

- **Date:** 2026-12-25
- **Status:** Accepted

## Context

ADR 0078 split the TypeScript bridge into the protocol's package and its React side. A reference application with Solid 2 views (`solid-js` 2.0.x) needs those views to draw scopes from presenters on the server. Its views read `scope.field` in JSX, and only the expressions that read a changed field update.

The coordinator keeps each view's scope in its `ViewBinding`. `setScope` changes that object in place, merging a patch (`"~": true`) or replacing the whole, and then calls the binding's single `forceUpdate` slot. A Solid view needs reads it can track, and a vsid may be drawn in more than one place.

The npm names `wdc-cube-remote-bridge` and `wdc-cube-remote-bridge-react` are published from another repository, and `wdc-cube-*` from the TypeScript framework. Packages of this repository under the same names would be taken for those.

## Decision

- **A third package,** `remote.bridge.solid`, builds on the protocol's package like the React side. Its facade has the React facade's method names (`configure`, `registerComponent(s)`, `createView`, `createBrowserView`, `bindView`, `submit`, `submitSilent`, `setFormField`, `setSecretFormField`, `getScope`, `isStopped`, `connect`, `onStart`, `onStop`), so a generated view contract works with either. Its peer is `solid-js` ^2.0.5. It holds no JSX and does not use `@solidjs/web`.
- **One store per scope.** `bindView` gives the scope as a Solid store, made the first time its binding is bound. The binding's `forceUpdate` reconciles the store with a copy of the scope, so only what reads a changed field is drawn again. Every component bound to the same vsid reads that store, so one slot is enough. The copy keeps the store from writing the coordinator's scope.
- **On screen from `bindView` to the component's disposal,** counted per vsid: the collector hears `mount` at the first and `unmount` at the last. Binding a view the host released throws. The browser's view is never dropped.
- **A view is registered and bound by its scope's emitter, on both sides.** The generator declares in each TypeScript emitter the type of its scope's state (`declare readonly state: CartState`, with no value). `bridge.register(CartEmitter, CartView)` registers a view under the emitter's `CLASS_ID`. `bridge.bindView(props, CartEmitter)` gives the scope's state, typed from the emitter, and the emitter, bound to the view. On the React side, `register` also takes a `BaseViewClass<CartEmitter>`, whose `scope` and `send` the bridge fills, and a view class registered under another scope's emitter does not compile. A scope with no generated contract registers under its view id, and the browser's view has `BrowserEmitter`. This replaces `registerComponents`, the `VIEW_ID` on a component, `BaseViewClass.FC` and the emitter each view made for itself.
- **The packages are named for this port:** `wdc-cube-java-remote-bridge`, `wdc-cube-java-remote-bridge-react` and `wdc-cube-java-remote-bridge-solid`. This replaces the names ADR 0078 gave.

## Consequences

- The Store's React shell aliases the new names, and CI runs the Solid side's tests after the React side's. Its views are classes exported as they are and registered under their emitters in `index.tsx`; a piece of a view with no scope of its own (`BasePanelClass`) still makes its emitter.
- The client runner of the conformance fixtures is a module of its own (`remote.bridge.typescript/test/ClientRunner.ts`). The Solid side runs `client/13-scope-patch.json` with views on screen and checks that each store matches the scope the coordinator keeps.
- The Store has no Solid shell. The first consumer is an application outside this repository.
- Tests: a patch draws again only what reads the field it changed, including a field inside a struct; a whole scope removes what it leaves out; a vsid drawn twice follows its scope in both places and leaves the screen with the last one; a released view can't be bound; one released on screen goes when it leaves it, and the browser's view stays; a view sent again after its release gets a new store.
