# WDC Framework — Cube Remote

Remote communication protocol for the Cube MVP engine, allowing **thin clients** (browser, desktop, mobile) to run the presenter logic on the server over WebSocket.

---

## Architecture

```mermaid
graph LR
    subgraph Server
        Host["remote.backend<br/>(RemoteDispatcher)<br/>+ remote.backend.javalin"]
        App["RemoteApplication"]
        Skel["Scope<br/>(dispatch, sync)"]
    end

    subgraph Client
        Bridge["Bridge<br/>(React, TeaVM, Flutter or Java)"]
        Coord["ScopeCoordinator"]
        VS["ViewBinding[]"]
    end

    Host <-->|"WebSocket<br/>JSON frames"| Bridge
    App --> Skel
    Bridge --> Coord
    Coord --> VS
```

---

## Submodules

| Submodule | Language | Description |
|-----------|----------|-------------|
| `remote.backend` | Java 21 | Server — `RemoteDispatcher` (the socket side, transport-free), `RemoteApplication`, `RemoteApplicationSupport`, `ScopeSerializer` |
| `remote.backend.javalin` | Java 21 | The host's routes for Javalin — `DispatcherController` (WebSocket), `SessionInitController`, `IndexHtmlController`, `RemoteHostModule` |
| `remote.bridge.java` | Java 21 | Java bridge (fat client) — `HostClient`, `HostClientSession`, `AbstractPresenterClient`, protocol 2 handshake (ECDH P-256, AES-GCM); used by `remote.shell.probe` and `remote.shell.swt` |
| `remote.bridge.typescript` | TypeScript | Thin-client bridge with no UI technology (npm `wdc-cube-java-remote-bridge`) — `ScopeCoordinator`, reconnection, data security, view GC |
| `remote.bridge.react` | TypeScript/React | Its React side (npm `wdc-cube-java-remote-bridge-react`) — the `bridge` API, `bindView`, `BaseViewClass`/`BasePanelClass` |
| `remote.bridge.solid` | TypeScript/Solid | Its Solid side (npm `wdc-cube-java-remote-bridge-solid`) — the same `bridge` API, `bindView` returning a store read field by field |
| `remote.bridge.teavm` | Java (TeaVM) | TeaVM thin-client bridge — same logic as React, compiled to JavaScript via TeaVM |
| `remote.bridge.flutter` | Dart/Flutter | Flutter thin-client bridge — `ScopeCoordinator`, `BaseView`/`BaseViewState`, reconnection, data security, view GC; used by the Flutter shells |

---

## remote.backend

Main server-side classes:

| Class | Responsibility |
|-------|----------------|
| `RemoteApplication` | Contract for remote apps — authentication, WS session, lifecycle |
| `RemoteApplicationSupport` | Delegated infrastructure — manages id, the attached `WebSocketConnection`, request numbering, expiration |
| `RemoteApplicationRegistry` | Registers and looks up active `RemoteApplication` instances |
| `RemoteDispatcher` | The socket side of the protocol, with no transport: handshake, refusals, session making, close codes |
| `RemoteBrowserPresenter` | Presenter of the thin client's "browser" (alert, `alertMessage`, start, history, keep-alive): a `BrowserScope` with `CLASS_ID` and the events it declares (`onStart`/`onHistoryChanged` on the reserved codes -1/-2), like the others; its view has the fixed id `7b32e816a191:0` and the scope holds the root presenter's scope in `content` |
| `RemoteViewImpl` | The remote view of a scope (`forScope`, by `CLASS_ID`): serializes the scope (whole, then patches of what changed), hands the events to the scope (`Scope.dispatch`, `Scope.sync`), and releases the views it no longer refers to when written again |
| `ScopeSerializer` | Serializes the scope → JSON via reflection, whole or as a patch of the props changed since a stamp (`"~": true`); a scope inside it is emitted as `"<field>ViewId"`, a list of scopes as `"<field>ViewIds"` |
| `RemoteAppSecurity` / `RemoteDataSecurity` | Session and data security |

---

## remote.bridge.typescript

TypeScript module that runs in the browser, with no UI technology (`remote.bridge.react` is its React side, `remote.bridge.solid` its Solid side):

| File | Responsibility |
|------|----------------|
| `ScopeCoordinator.ts` | Central coordinator — WebSocket, reconnect, GC, render scheduling |
| `FlushRequestContext.ts` | Serializes forms and sends events to the server |
| `ReconnectController.ts` | Linear backoff for reconnection (`min(2000·n, 120000)` ms) |
| `ViewGarbageCollector.ts` | Removes from the view map the views the server released that are not mounted |
| `ViewBinding.ts` | Holds the scope of an individual view (`getScope`; `setScope` replaces it, or merges a patch) |
| `DataSecurity.ts` / `ChannelCrypto.ts` | The connection key (protocol 2 handshake: ECDH P-256 + HKDF-SHA256) and AES-GCM per value; Web Crypto, or noble on plain HTTP |
| `ClientStorage.ts` / `EncryptedLocalStorage.ts` | Session, persistent and persistent-secure client storage (secure entries under the `sec.` prefix, encrypted at rest) |
| `utils/` | Base64, UTF8, LangUtils |

---

## remote.bridge.teavm

Java/TeaVM equivalent of the React bridge:

| Class | Responsibility |
|-------|----------------|
| `ScopeCoordinator` | Same logic — WebSocket, view factory, rendering via `requestAnimationFrame` |
| `FlushRequestContext` | Server ↔ client context exchange |
| `ReconnectController` | Linear backoff (`min(2000·n, 120000)` ms) |
| `ViewGarbageCollector` | View GC |
| `ViewBinding` | Local copy of a view's scope (its `values`) |
| `DataSecurity` / `Handshake` | The connection key (protocol 2 handshake, Web Crypto ECDH + HKDF, or the shell's `crypto-compat.js` on plain HTTP) and AES-GCM per value |
| `JsonParser` | Lightweight JSON parsing for TeaVM |
| `RemoteView` | Interface of the client-side views: `getVsid()`, `getElement()`, `forceUpdate()` |
| `interop/` | JS bindings: `Console`, `Timers`, `JsRunnable`, etc. |

---

## Maven Coordinates

```xml
<!-- Backend (server), with its Javalin routes -->
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-cube-remote-backend-javalin</artifactId>
    <version>2.0.0</version>
</dependency>

<!-- TeaVM bridge (thin client) -->
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-cube-remote-bridge-teavm</artifactId>
    <version>2.0.0</version>
</dependency>
```
