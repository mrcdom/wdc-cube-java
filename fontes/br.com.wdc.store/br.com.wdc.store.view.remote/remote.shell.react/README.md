# WDC Store — React Client

SPA frontend for the WDC Store system, built with **React 19**, **TypeScript** and **Spectrum Web Components** (`@swc-react`). It communicates with the Java backend over a **bidirectional WebSocket**, receiving the presenters' serialized scopes (each one's view state) and sending events back.

## Stack

| Technology                           | Version | Purpose                   |
| ------------------------------------ | ------- | ------------------------- |
| React                                | 19      | Reactive UI               |
| TypeScript                           | ES2024  | Static typing             |
| Spectrum Web Components (@swc-react) | 1.12    | Visual components         |
| Bootstrap Icons                      | 1.11.3  | Icons (`bi bi-*` classes) |
| Sass                                 | 2.3     | View stylesheets          |
| Vite                                 | 8.4     | Bundler                   |
| Prettier                             | 3.8.2   | Code formatting           |

The protocol client (coordinator, WebSocket, crypto, storage) is the framework module `remote.bridge.typescript` (`wdc-cube-java-remote-bridge`), and its React side (the `bridge` API, `BaseViewClass`, `BasePanelClass`) is `remote.bridge.react` (`wdc-cube-java-remote-bridge-react`); both are taken from their sources, through aliases of the same names.

## Project Structure

```mermaid
graph TD
    src["src/"]
    src --> indexHtml["index.html"]
    src --> scss["scss/<br/><small>app.scss, _components.scss, _utilities.scss, _swc.scss;<br/>generated/_tokens.scss (design tokens)</small>"]
    src --> scripts["scripts/"]

    scripts --> indexTsx["index.tsx<br/><small>Bootstrap: configure, register views, render</small>"]
    scripts --> swcTs["swc.ts<br/><small>Re-exports of the @swc-react components</small>"]
    scripts --> globalSel["global-sel.ts<br/><small>GlobalSel and moduleSel</small>"]

    scripts --> bridge["bridge/index.tsx<br/><small>Re-exports wdc-cube-java-remote-bridge-react<br/>(bridge, BaseViewClass, BasePanelClass)</small>"]

    scripts --> utils["utils/ — Utilities"]
    utils --> OtherUtils["DateUtils.ts, NumberUtils.ts, EndpointUtils.ts"]
    utils --> I18nUtils["I18n.ts, DatePattern.ts<br/><small>Texts and dates in the user's language</small>"]
    scripts --> generated["generated/<br/><small>messages.ts (keys, formatter, en-US), messages.pt-BR.ts (loaded by loadLanguage before the first drawing, LANGUAGE_LOADED), contract/ (GenerateViewContract)</small>"]

    scripts --> views["views/ — Components (each with its *-sel.ts and .scss)"]
    views --> RootView["RootView.tsx<br/><small>Auth container; the dialog over the content</small>"]
    views --> SlotView["SlotView.tsx<br/><small>Generic slot</small>"]
    views --> browser["browser/BrowserView.tsx<br/><small>Connection, alerts, loading</small>"]
    views --> login["login/LoginView.tsx"]
    views --> home["home/<br/><small>HomeView, HeaderPanel, ContentPanel,<br/>ProductsPanel, PurchasesPanel, StoreLogo</small>"]
    views --> product["product/ProductView.tsx"]
    views --> cart["cart/<br/><small>CartView, CartItemView</small>"]
    views --> receipt["receipt/ReceiptView.tsx"]
    views --> dialog["dialog/<br/><small>ConfirmView, AlertView, DialogFrame<br/>(drawn by RootView over the content)</small>"]

    bridgeReact["remote.bridge.react (framework)<br/><small>bridge, ReactViews, BaseViewClass, BasePanelClass</small>"]
    bridgeFw["remote.bridge.typescript (framework)<br/><small>ScopeCoordinator, FlushRequestContext, ReconnectController,<br/>DataSecurity, ViewBinding, ViewGarbageCollector, ClientStorage, EncryptedLocalStorage</small>"]
    bridge --> bridgeReact
    bridgeReact --> bridgeFw
```

## Styles

The views take every class from a typed sel, never from a string (ADR 0122):

- **The page's styles** are `scss/app.scss`, linked from `index.html`: the shared components (`_components.scss`, the
  Store's own), then the utilities (`_utilities.scss`, generic and unprefixed), then the Spectrum components' settings
  (`_swc.scss`). `GlobalSel` (`scripts/global-sel.ts`) names their classes.
- **Each module** (a folder of `views/`) has a sheet (`cart.scss`) and a sel (`cart-sel.ts`) that imports it and adds
  its classes to `GlobalSel` with `moduleSel`. A key `GlobalSel` already has is a type error.
- **The names** are BEM with the `wdc-` prefix: `wdc-cart__footer-total`, `wdc-tab-nav__item--active`.
- **A view** writes `className={Sel.footerTotal}` or `className={clsx(Sel.flexCol, Sel.gap12)}`; only the icon font's
  classes (`bi bi-cart3`) are text. A class picked at run time comes from a typed map of sel keys.
- **A later sheet wins a tie**: a utility overrides a shared component, and a module overrides both.
- **The guard**, `test/selectors.test.mjs` (in `pnpm test`), fails on a class with no sel, a sel with no rule, a
  `wdc-` class or a `className` literal in a view, or a stylesheet imported outside a sel.

To add a class: write the rule in the module's sheet, nested in its block, and its key in the module's sel.

## How It Works

### Lifecycle

1. **Bootstrap** (`index.tsx`): Calls `bridge.configure("~rr:")`, registers each view under its emitter (`bridge.register(LoginEmitter, LoginView)`) and renders `bridge.createBrowserView()` inside the Spectrum `<Theme>`
2. **Connection** (`BrowserView`): On mount, calls `bridge.onStart()`, which opens the WebSocket
3. **Receiving scopes**: The backend sends serialized scopes over WebSocket → `applyScopes()` updates the `ViewBinding`s → React re-renders
4. **Sending events**: User actions call the sender the contract generates for the event, through the view's emitter (`this.send.onEnter(userName, password)`, the `LoginEmitter` from `generated/contract/presenter/open/login/LoginScope.ts`, bound to the view), which sets the form data and calls `bridge.submit(vsid, eventId)`, sending the event to the corresponding presenter on the backend over WebSocket; while the connection is down the bridge refuses it, and nothing the user did then runs later (ADR 0121)

### View Pattern

Each view is a class that extends `BaseViewClass` of its scope's emitter, registered under that emitter; the bridge makes the function component that draws it:

```typescript
export default class LoginView extends BaseViewClass<LoginEmitter> {
  override render({ className }: ViewProps) {
    const { scope } = this
    // ... rendering based on the scope received from the backend
  }

  readonly emitLogin = () => {
    // ... read userName and password from the fields
    this.send.onEnter(userName, password)
  }
}

// index.tsx
bridge.register(LoginEmitter, LoginView)
```

- The **scope** (`this.scope`) comes from the backend (presenter); it is not managed locally
- The scope's type (`LoginState`, which the emitter declares as its `state`) and the structures it carries are generated from the presentation's scope (`GenerateViewContract`), with each field's doc
- **Events** go through the generated emitter (`this.send.onEnter(userName, password)`; it reads the view's `vsid` when it sends, and its class holds the `CLASS_ID` the view registers under), which sets the form data (ciphering the values the scope ciphers) and submits the event's code; a view never names a code or a form data name
- Each view is registered under its emitter, whose `CLASS_ID` is that of the scope it draws on the backend; a view class registered under another scope's emitter does not compile

### WebSocket Communication

- **Protocol**: WebSocket with the `wdc` subprotocol
- **Keep-alive**: Automatic every 15 seconds to keep the connection alive
- **Reconnection**: Progressive backoff (2s, 4s, 6s, ... up to 120s) with an option to reconnect immediately
- **Security**: Each connection agrees on its own AES-256-GCM key with the host (remote protocol version 3: ephemeral ECDH P-256 + HKDF); sensitive data (e.g. the login password, via `bridge.setSecretFormField()`, ciphered when its request goes out) travels ciphered with it

### Activity Indicator

While a user submit is in flight (`submitting` in the browser view's scope), `BrowserView` shows a thin animated bar (`browser.scss`, `&__loading-bar`) with `position: fixed` at the top of the page, so it does not affect the layout. It appears only if the response takes more than 200 ms and clears itself after 15 s; keep-alives do not trigger it.

## Import Alias

The `@root/*` alias maps to `./src/scripts/*`:

```typescript
import bridge, { BaseViewClass } from "@root/bridge"
```

Configured in `vite.config.mts` (Vite) and `tsconfig.json` (TypeScript/IDE).

## Build Output

The compiled assets are generated into:

```
work/deployment/remote.shell.react/
```

The backend serves that folder (with `context.html`, copied from `public/`) at `/remote.shell.react/`.

## Commands

```bash
# Install dependencies
pnpm install

# Development (watch mode)
pnpm run watch

# Production build
pnpm run build

# Type check (the bundler does not check types)
pnpm run typecheck

# Format code
pnpm run format

# Check formatting
pnpm run format:check
```

From the repository root, `./work/bin/build-frontends.sh react` runs this module's `build.sh` (clean build).

## Formatting (Prettier)

| Rule           | Value       |
| -------------- | ----------- |
| Semicolons     | No          |
| Quotes         | Double      |
| Trailing comma | All         |
| Width          | 120 columns |
| Indentation    | 2 spaces    |
