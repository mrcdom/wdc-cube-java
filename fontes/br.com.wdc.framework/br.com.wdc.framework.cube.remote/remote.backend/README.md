# remote.backend

Server-side infrastructure for the **Cube MVP** remote presentation protocol. Provides the generic abstractions that any application based on the Host/Shell protocol must implement — it is the server side of the protocol, independent of business domain.

## Responsibility

Manages the lifecycle of remote sessions (security handshake, event reception, scope serialization, delta delivery) with no transport of its own: the `RemoteDispatcher` sees each socket as a `WebSocketConnection`, which the WebSocket route of a given server adapts (`remote.backend.javalin`, for Javalin). The concrete application implements `RemoteApplication`, holds the `RemoteApplicationSupport` its `RemoteHosting` makes (`getRemote()`) and installs it as its host (`useHost(support.clientHost())`), which takes the cube's client hooks: the client's storage, its address, the history, ciphered values, files and where loads run (ADR 0106). This module is the remote host's rendering technology: every scope is drawn by a remote view (`RemoteViewImpl`) identified by its `CLASS_ID`, made the first time a scope that holds it is written; the presenters never deal with views.

## Main Classes

| Class | Responsibility |
|-------|----------------|
| `RemoteApplication` | SPI — interface the concrete application implements; its default methods delegate to `getRemote()` (views, dirty tracking, session, security) |
| `RemoteApplicationSupport` | Per-session infrastructure the application delegates to: view map (by id, and `viewOf(scope)` by scope), dirty tracking, event dispatch, history signing, client storage, JSON delta response generation |
| `RemoteHosting` | What every remote application shares (ADR 0106): makes its sessions' registry and each session (`attach` in the application's constructor, then the first view, the life span and the first message, `whenMade`; a making that fails is released), the limits as configuration gives them (`withLimits`; per client address, `withAddressLimits(sessionsPerAddress, sessionInitsPerMinute)`, ADR 0118), the release once (`release(app, releaseApp)`, then the session leaves the registry), and `forEachApplication` for a notice to every live session |
| `RemoteSigningKey` | The 32-byte key that signs session ids and addresses, derived from a secret and a label the application names (`from(secret, label)`), the same on every instance of one configuration |
| `RemoteApplicationRegistry` | Registry of instances per session; creates, looks up and removes `RemoteApplication` by `sessionId`; enforces a capacity limit. It starts its background work with `init(scheduler, cleanUp)`: the flush of the views changed off a message and the release of the expired sessions, both required, so it refuses no scheduler (ADR 0110). For an application that measures or runs as several instances, it tells of each client message handled (`onMessage`) and of each session made here (`onCreated`), and releases a session no socket holds (`releaseIdle`) |
| `RemoteViewImpl` | The remote view of a scope (made by `forScope`, by `CLASS_ID`): installs itself as the scope's updater; `update()` marks it dirty, `resend()` makes its next writing whole, `redraw()` does both; `syncClientToServer()` and `submit()` go to the scope (`Scope.sync`, `Scope.dispatch`); `writeScope()` serializes the scope — whole the first time, after `Scope.changed()` and after `resend()`, otherwise as a patch of the props changed since its previous write, or nothing when none did — and releases the views its fields written referred to the last time and no longer do (a view is released once no view refers to it, with the views it referred to in turn); `release()` takes the updater back and puts the id in `releasedViews` for the client |
| `RemoteDispatcher` | The protocol's socket side, transport-free: `connected`, `received` and `closed` for each `WebSocketConnection`; closes a socket that sends no handshake in 10 s (1008); validates the `appId`, takes the session over (closing the replaced socket with 4004), answers the handshake (ECDH P-256 + HKDF), refuses what comes before one (4002), discards malformed messages, makes the session from the first message after its handshake (1011 when it cannot, 4003 when full or when the client's address holds its share) and hands the rest to the application |
| `WebSocketConnection` | A socket as the dispatcher sees it: `id()`, `sendText`, `close(code, reason)`, `clientIp()` |
| `RemoteProtocol` | The wire's constants (version, close codes, `-1` for a new page) and readers (`requestIdOf`, `isHandshake`, `isNewPage`, `malformed`) |
| `RemoteBrowserPresenter` | Presenter of the client's root "browser" view (fixed vsid `7b32e816a191:0`): start (`-1`) and history (`-2`) navigation, alerts (`1`, the `alertMessage` field, `{id, args}`), keep-alive (`2`); its `BrowserScope` holds the root presenter's scope in `content`. The unexpected-error alert (`-1`, `alertUnexpectedError`) carries only the cause's message, which the client words in its user's language |
| `ScopeSerializer` | Serializes a scope to JSON via reflection (for each dirty view): whole the first time, then as a patch (`"~": true`) of the props changed since the view's previous write; a scope inside it goes out as `"<field>ViewId"`, a list of scopes as `"<field>ViewIds"` |
| `RemoteAppSecurity` | HMAC-SHA256 signing, with the key the application gives (`withKey`), of the `appId` (`newSessionId`, `isSessionId`) and of the navigation address (`sign`, `verify`, constant-time) |
| `RemoteDataSecurity` | The key the current connection agreed on (ECDH P-256 + HKDF, in the `RemoteDispatcher`'s handshake), and the AES-GCM ciphering of sensitive values with an IV per value |
| `RemoteClientFiles` | The session's reads of the client's files (ADR 0103): each read the application asks for goes in the next message's `fileRequests`, and the binary frames the client answers with fill it, cut at its limit; a read whose socket drops fails |
| `RemoteDownloads` | The files the session offers: each gets an address signed for the session, `download/<id>?exp=&sig=`, good for an hour, at most 100 kept; a file to save at once empties its prop once fetched. `remote.backend.javalin` serves the addresses |
| `CapacityExceededException` | Thrown when the maximum number of concurrent sessions is reached |

The HTTP and WebSocket routes for Javalin are in [`remote.backend.javalin`](../remote.backend.javalin/README.md).

## Conformance

`HostConformanceTest` runs the host fixtures (`../conformance/host`) against the `RemoteDispatcher` with a conformance application, in the process. The test jar carries that application and the fixture matcher, for the transport modules' runners.

## Dependencies

- `framework-cube` — Cube MVP engine (`Scope`, presenters)
- `com.google.code.gson` — JSON serialization
- `org.apache.commons:commons-lang3`
- `commons-codec` — Base64/Hex encoding for crypto

## Build

```bash
cd fontes && mvn clean install -pl br.com.wdc.framework/br.com.wdc.framework.cube.remote/remote.backend -am
```
