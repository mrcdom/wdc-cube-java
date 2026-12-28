# remote.bridge.teavm

TeaVM bridge for the **Remote Cube MVP** Host/Shell protocol. Implements the client (shell) side of the protocol in Java compiled to JavaScript via **TeaVM** — connects to `remote.host` over WebSocket using the browser's Web Crypto API, without any external JS runtime.

It is the TeaVM counterpart of the React (`remote.bridge.react`) and Java (`remote.bridge.java`) bridges. Consumed by `remote.shell.teavm` (WDC Store application) and any other TeaVM shell on the same protocol.

## Main Classes

### Protocol & Scopes

| Class | Responsibility |
|-------|----------------|
| `ScopeCoordinator` | Manages the WS connection and the request/response cycle, distributes scope updates to the active views, shows the host's address in the page's history |
| `Browser` / `JsBrowser` | What the bridge asks of the page (WebSocket, timers, cryptography, the tab's keys, address and history, console); `JsBrowser` is the browser's, through TeaVM — a test supplies its own |
| `ViewBinding` | Scope of a view: receives its values from the coordinator (`setValues` for a whole scope, `mergeValues` for a patch, `"~": true`) and notifies the view via `forceUpdate()` |
| `RemoteView` | Interface of the TeaVM remote views: `getVsid()`, `getElement()`, `forceUpdate()` |
| `FlushRequestContext` | Owns the WebSocket: the handshake of each connection, then serializes and sends events to the host; manages the queue of pending flushes |
| `Handshake` | The handshake messages of protocol version 3: the client's first message, and how the host's answer is read |
| `ReconnectController` | Linear backoff on WebSocket reconnection: `min(2000·n, 120000)` ms; the failed attempt shows on the Browser View as `error: {numAttempt, delay}`, data only |
| `ViewGarbageCollector` | Cleanup of deallocated views when the host sends a removal signal |
| `DataSecurity` | Holds the current connection's key and ciphers sensitive values with it (AES-256-GCM); mirrors the server's `RemoteDataSecurity` |
| `ClientStorage` / `EncryptedLocalStorage` | Client storage scopes; secure entries live in `localStorage` under the `sec.` prefix, encrypted at rest |
| `JsonParser` | Lightweight JSON parser compiled to JS (no external library dependency) |

### Interop (JSO bridges)

| Class | Responsibility |
|-------|----------------|
| `Console` | `console.log/error/warn` |
| `Cookies` | Reading/writing browser cookies |
| `Timers` | `setTimeout` / `clearTimeout` |
| `WebCrypto` | The protocol's cryptography: P-256 key pair, ECDH + HKDF-SHA256 connection key, AES-256-GCM values; `crypto.subtle`, or `wdcCryptoFallback` where it does not exist |
| `JsRunnable` | JS callback with no parameters |
| `JsIntConsumer` | JS callback with an integer parameter |
| `JsStringConsumer` | JS callback with a string parameter |
| `JsObjectConsumer` | JS callback with an object parameter |

## Protocol Version 2

The bridge speaks version 2 of the remote protocol, as the conformance fixtures specify it ([conformance/README.md](../conformance/README.md); the reasons behind it in [docs/bridge-skeleton-protocol.md](../../../../docs/bridge-skeleton-protocol.md)). The page asks the host for its session id (`GET /api/session/init`); there is no long-lived key on either side.

1. **Handshake.** On every WebSocket open, the first and only message is `{"requestId": <last request answered, or -1>, "appId": "<the session id>", "clientKey": "<Base64 SPKI of an ephemeral P-256 public key>", "protocol": 3, "path": "<the page's address>", "newPage": <true until a handshake of the page was answered>}`. Nothing else goes out until the host answers with its `serverKey`.
2. **Connection key.** `HKDF-SHA256(ikm = the 32-byte ECDH x-coordinate, salt = UTF-8 session id, info = "wdc-cube-remote/aes-256-gcm/v1", 32 bytes)`, an AES-256-GCM key held by `DataSecurity` while the connection lasts. A reconnection agrees on a new one.
3. **The queue.** Every message carries its `requestId`; requests are numbered from 0 with each page. The answer to the handshake says the last request the host ran: the queue drops up to there and sends the rest again (a number above every request of the page makes the next one numbered after it). Right after the answer, the first message goes out at once — the requests that waited, or a keep-alive when none did — with what the page keeps (`storage`, each value ciphered with the new key) and its language and time zone (`locale`: the browser's, or what `ScopeCoordinator.locale` reads; again in the next message after either changes); the answer to the handshake never carries storage. The keep-alive is the Browser View's event `7b32e816a191:0:2`, a request like any other. Messages the host sends while the key is being derived are held and handled after.
4. **Ciphered values.** `Base64(IV(12) ‖ ciphertext ‖ tag(16))`, standard Base64 with padding, a random IV per value: storage values in both directions and sensitive event parameters (`p.password`). A value to cipher while there is no key waits for the next one; a sensitive value never goes out in plaintext.
5. **The address.** The host's `uri` is shown as the page's hash: the page's first address and the answer to a Back or Forward take the place of the browser's entry (`history.replaceState`), any other is a new entry (`history.pushState`), and the address the page is at already adds none. An address with `"uriReplace": true` takes the place of the entry, or goes back to the entry before when it is that one (each new entry keeps the addresses of the entries before it, the last 32, in `history.state.trail`); with `"uriReplaceUnder"` it takes the place of the entries just before it of those places too, going back to the earliest of them, or to the entry before them when it is that one; the host is told nothing of those Backs (ADRs 0102, 0114). While a Back waits for its answer, an address from an earlier request (the answer to a handshake) changes nothing. The bridge keeps the last address in a key of its own (`wdc-bridge:<namespace>intent` in `localStorage`, outside the application's storage), which a native shell starts from.
6. **A page that stops.** The host refused the version (`{"error":"unsupported-protocol","protocols":[2]}`, or close `4002`), the page has no cryptography (no `crypto.subtle` and no fallback), or another tab took the session over (close `4004`): the bridge sends nothing more, does not reconnect, and shows the browser's alert, `alertMessage: {"id": -1, "args": [<text>]}` on the Browser View (created if the host never sent its scope). The texts are `ScopeCoordinator.outdatedMessage`, `insecureMessage` and `takenOverMessage` (English by default; a shell sets them in its user's language); `isOutdated()` says the page stopped, and the alert's OK (`submit(BROWSER_VSID, 1)`) reloads the page. Close `4001` forgets the tab's session id and reloads; refused again before a handshake was answered, the page stops as out of date. Any other close (`1006`, `1011`, `4003`) is a failed attempt, and the page connects again.

### Pending navigation

A navigation's message that says more is coming — `uri` with `"pending": true` (§9.3) — is held by `FlushRequestContext`, together with every message after it, until one arrives without `"pending": true` or 1000 ms pass (`setTimeout`). Then the held messages are drawn in order in one task — `uri`, scopes, then `releasedViews` — so the views draw once (the answered `requestId`s and the `storage` of a held message count when it arrives): the user keeps seeing the screen they were on, then sees the new one with its data. A message with `"pending": true` and no `uri` is applied at once. When the connection drops, what is held is applied before the reconnection starts (it arrived whole; the reconnection writes every scope again); when the page stops, it is dropped.

### Plain HTTP (non-secure context)

`crypto.subtle` exists only over HTTPS or on `localhost`. Elsewhere, `WebCrypto` uses the global `wdcCryptoFallback` — P-256 ECDH, HKDF-SHA256 and AES-256-GCM from @noble, with identical parameters — which the page must load before the app. The WDC Store remote shell ships it as `js/crypto-compat.js` (source and build in `remote.shell.teavm`: `src/main/js/crypto-compat.mjs`, `pnpm run build:crypto-compat`, checked by `pnpm run test:crypto-compat`). `EncryptedLocalStorage` has no fallback: without `crypto.subtle` its values live in memory only.

## Dependencies

- `org.teavm:teavm-jso` — JSO API (scope: provided)
- `org.teavm:teavm-jso-apis` — browser APIs (WebSocket, etc.) (scope: provided)

## Build

```bash
cd fontes && mvn clean install -pl br.com.wdc.framework/br.com.wdc.framework.cube.remote/remote.bridge.teavm
```

## Tests

The JVM tests run the protocol's own code — `ScopeCoordinator`, `FlushRequestContext`, `ReconnectController` — over a `FakeBrowser` (fake WebSockets, the page's time, the tab's storage and history, the protocol's cryptography on the JVM), with the test playing the host:

- `ClientConformanceTest` runs every client fixture of `conformance/client/`, 01 to 15, history included.
- `ClientProtocolTest`: the queue sent again after a handshake, the keep-alive as the first message, the history's choices, a stopped page's OK.
- `HandshakeTest`: the handshake's messages.

`JsBrowser`, the browser's side, is checked in the browser, against a host.
