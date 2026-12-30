# remote.bridge.typescript

TypeScript client of the **Remote Cube MVP** Host/Shell protocol, with no UI technology (npm package `wdc-cube-java-remote-bridge`). It runs in the browser: connects to `remote.host` over WebSocket, agrees on each connection's key with the host (remote protocol version 3: ephemeral ECDH P-256 + HKDF-SHA256 → AES-256-GCM), keeps the scopes the host publishes (each presenter's view state, serialized), sends the views' events and keeps the page's storage.

A technology binding draws the views: [`remote.bridge.react`](../remote.bridge.react/README.md) (`wdc-cube-java-remote-bridge-react`) is the React one, [`remote.bridge.solid`](../remote.bridge.solid/README.md) (`wdc-cube-java-remote-bridge-solid`) the Solid one. It is the TypeScript counterpart of the Java (`remote.bridge.java`) and TeaVM (`remote.bridge.teavm`) bridges.

> `packaging=pom` module — contains only TypeScript source code; it produces no JAR.

## Structure

```
src/
  index.ts                  # Public entry: what a technology binding and a shell use
  ScopeCoordinator.ts       # The session id, the history, the view bindings by vsid, events out, the page's stop
  ViewBinding.ts            # Holds one view's scope: getScope; setScope replaces it, or merges a patch ("~": true)
  ChannelCrypto.ts          # Protocol version 3 primitives: ECDH P-256, HKDF-SHA256, AES-256-GCM; Web Crypto
                            # when available, @noble/curves + @noble/hashes + @noble/ciphers on plain HTTP
  DataSecurity.ts           # The current connection's handshake and key; ciphering waits for the key
  ClientStorage.ts          # ClientStorage contract + the Web Storage ones; the bridge's own keys (SESSION_ID_KEY,
                            # RELOADED_KEY); secure entries use the "sec." prefix
  EncryptedLocalStorage.ts  # Web Storage entries under "<storageNamespace>sec.", encrypted at rest
  FlushRequestContext.ts    # Connection lifecycle (handshake, first message, close codes), the numbered queue of
                            # requests, the host's messages applied in order (and held while a navigation's loads
                            # are pending), the page's address in the browser history
  ReconnectController.ts    # Linear backoff on WS reconnection: min(2000·n, 120000) ms
  ViewGarbageCollector.ts   # Drops the views the host released, once off screen; never the browser's view
  SecretValue.ts            # A form value that goes out ciphered (a password)
  types.ts                  # Shared types (BrowserScope, BrowserAlert, FormMapType)
  constants.ts              # Protocol constants (version, browser view's event codes, close codes, default alerts)
  utils/
    Base64.ts                 # Base64 encode/decode
    UTF8.ts                   # TextEncoder/TextDecoder helpers
    LangUtils.ts              # General utilities
test/
  conformance.test.ts         # Runs ../conformance/client/*.json against the bridge (fake WebSocket as the host)
  ClientRunner.ts             # Runs one fixture's steps; the Solid side runs a fixture through it with views on screen
  FixtureMatcher.ts           # The fixtures' matching rules (conformance/README.md → Matching)
  remoteHost.ts               # The host's end for the tests: fake WebSocket, Node's crypto
  browserGlobals.ts           # The browser globals the bridge reads, for running it in Node (a fake tab history too)
  channelCrypto.test.ts       # The primitives, both implementations (RFC 5869 vector, ECDH, tampering)
  bridgeSession.test.ts       # Queued requests, ciphering before the handshake, reconnection with a new key, the stop
  coreWithoutReact.test.ts    # The entry and what it imports import no React
```

## Using it

A technology binding makes one `ScopeCoordinator` per page, draws each view from its binding, and tells the collector when a view enters and leaves the screen:

```ts
import { ScopeCoordinator } from "wdc-cube-java-remote-bridge"

// the prefix of this page's keys in the browser's storage ('' by default); the alerts in the user's language
const coordinator = new ScopeCoordinator("~rr:", { outdatedMessage, takenOverMessage, insecureMessage })

const binding = coordinator.viewBinding(vsid) // the binding of a view, made empty if no scope came yet
binding.forceUpdate = () => redraw() // called when a new scope arrives
coordinator.findView(vsid) // the binding of a live view; null once the host released it
coordinator.viewGarbageCollector.mount(vsid) // the view entered the screen
coordinator.viewGarbageCollector.unmount(vsid) // and left it

coordinator.setField(vsid, "street", street) // a form field (a generated writer): the form data and the view's state
coordinator.setFormField(vsid, "p.userName", userName)
coordinator.setSecretFormField(vsid, "p.password", password) // ciphered when its request goes out
coordinator.submit(vsid, 1) // false while the connection is down: the event is refused (ADR 0121)
coordinator.onStart() // connects, and sends the page's start (event -1)
```

## Pending Loads

A navigation whose loads are still on their way comes in a message with `uri` and `"pending": true` ([docs/bridge-skeleton-protocol.md](../../../../docs/bridge-skeleton-protocol.md) §9.3). The bridge holds it, with every message after it, until one comes without `"pending": true`, or `PENDING_HOLD_MS` (1000 ms) pass; then it applies them all, in order, in one drawing: the user keeps seeing the screen they were on, then sees the new one with its data. Everything in a held message waits — scopes, `uri`, storage, released views, the requests it answers (the "submitting" indicator stays meanwhile). A message with `"pending": true` and no `uri` is applied at once. When the connection ends, what is held is applied then, with the key of the connection it came on: the host counts it as delivered — its storage and the requests it answered must not be lost.

## Security

The bridge speaks **remote protocol version 3** (`PROTOCOL_VERSION`, [docs/bridge-skeleton-protocol.md](../../../../docs/bridge-skeleton-protocol.md) §6), like the Java and TeaVM bridges:

1. **Session identity**: a tab with no session id asks the host for its own (`GET /api/session/init`, which answers `{"appId": "…"}`), then keeps it in session storage (`SESSION_ID_KEY`), so an F5 reuses the same session; two tabs opened at once get two.
2. **Handshake, on every connection** (the first and each reconnection): the first message is `{"requestId": <the last request answered, or -1>, "newPage": <true until a handshake of this page was answered>, "path": "<the page's hash>", "appId": "<the session id>", "clientKey": "<Base64 SPKI of an ephemeral P-256 public key>", "protocol": 3}`. Nothing else goes out until the host answers `{"requestId": …, "protocol": 3, "serverKey": "..."}`. The client drops its queue up to that `requestId` (and numbers its next request after it, when the host ran more than the page made), then sends its first message at once: the requests that waited, or a keep-alive when none did, with the `storage`, ciphered with the new key, and the page's `locale` — `{"language", "timeZone"}`, the browser's `navigator.language` and `Intl` time zone unless `BridgeOptions.locale` gives a reader of its own. The `locale` goes again in the next message after either value changes, never in between (ADR 0101).
3. **Connection key**: `HKDF-SHA256(ikm = ECDH x-coordinate (32 bytes), salt = UTF-8 session id, info = "wdc-cube-remote/aes-256-gcm/v1")`, 32 bytes. No long-lived key exists on either side.
4. **Ciphered values** (storage in both directions, sensitive event parameters such as `p.password` via `setSecretFormField()`): AES-256-GCM, 128-bit tag, a random 12-byte IV per value, `Base64(IV ‖ ciphertext ‖ tag)`. A secret form value is kept as typed until its request goes out, and ciphered then with the key of the connection it goes on — one typed while the connection was down goes out with the next connection's key, never in plaintext. A storage value that does not authenticate is refused.
5. **The page stops** (`stop(reason)`, `StopReason`): on `{"error": "unsupported-protocol"}` or close `4002` (`outdated`), when another tab takes its session over (close `4004`, `takenOver`) and when it can't make the key pair of its connection (`insecure`). It sends nothing more and never reconnects — an attempt to connect again in progress is dropped, and the browser view no longer shows it —, and the browser view shows the alert `{"id": -1, "args": ["<the reason's text>"]}` (`alertMessage`; `outdated` tells a view the alert is the bridge's own); its OK reloads the page. A page stops once: a later reason does not replace the first. A handshake that could not be sent is no failure to make the key: the socket's close reconnects.
6. **A refused session** (close `4001`, `sessionInvalid()`): the tab forgets its session id and the page reloads, marking it (`RELOADED_KEY`); refused again before a handshake was answered, the page stops instead. A handshake answered (`sessionAccepted()`) takes the mark away.
7. **Navigation signature**: `sign` parameter on each intent, validated by the host.

Web Crypto exists only in secure contexts (HTTPS or localhost); over plain HTTP the bridge uses `@noble/curves`, `@noble/hashes` and `@noble/ciphers`, with identical parameters. A page whose channel cryptography can't make its key pair (a `channelCrypto` that needs Web Crypto, on plain HTTP) stops and tells the user it needs a secure connection.

## Requests and the history

Every message carries `requestId`. The page numbers its requests from `0` (a reload starts again: nothing is kept in the tab for it); the host answers with the last one it ran, and the page drops its queue up to there and sends the rest again on the next socket. The keep-alive is the browser view's event `2` (`ON_KEEP_ALIVE`), a request of its own.

The host's `uri` is the page's hash: the page's first address and the answer to a Back or Forward take the place of the browser's entry (`replaceState`), any other is a new entry (`pushState`), and the address the page is at adds none. An address with `"uriReplace": true` takes the place of the entry, or goes back to the entry before when it is that one (each new entry keeps the addresses of the entries before it, the last 32, in `history.state.trail`); with `"uriReplaceUnder"` it takes the place of the entries just before it of those places too, going back to the earliest of them, or to the entry before them when it is that one; the host is told nothing of those Backs (ADRs 0102, 0114). While a Back waits for its answer, an address that answers an earlier request (the answer to a handshake) changes nothing.

## Files

A view hands the files the user chose to its emitter's sender (`send.onChangeImage(file)`, a `File` or a `Blob`): the coordinator keeps them (`chooseFiles`) and the event's form data says what they are, `{"id", "name", "size", "type"}`. When the host asks for one (`"fileRequests"`), the coordinator answers at once, also while it holds a message, in binary frames of 32 KiB on the same socket, and forgets a file once it sent it whole; `onFileProgress(listener)` tells how each goes. A download in a scope (`{"name", "type", "url"}`) is fetched at `downloadUrl(download)`, relative to the session's dispatcher address; `saveDownload(download)` saves it once, or opens it when it is `inline` (ADR 0103).

## Tests

An application that takes the bridge from its sources (an alias to `src/index.ts`, as the WDC Store's React shell does) resolves the bridge's own dependencies (`@noble/*`) from this folder, which the workspace's install fills (`pnpm install` anywhere in `fontes/`; the shell's pom and `build.sh` run it).

```bash
pnpm install
pnpm test       # Vitest: the client conformance fixtures, the crypto (both implementations), the connection lifecycle
CONFORMANCE_CLIENT_FIXTURES=/some/copy pnpm test   # the fixtures of another folder (a mutated copy, say)
```
