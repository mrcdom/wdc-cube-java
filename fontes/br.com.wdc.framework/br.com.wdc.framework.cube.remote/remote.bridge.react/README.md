# remote.bridge.react

TypeScript/React bridge for the **Remote Cube MVP** Host/Shell protocol. Implements the client (shell) side of the protocol in the browser — connects to `remote.host` over WebSocket, agrees on each connection's key with the host (remote protocol version 2: ephemeral ECDH P-256 + HKDF-SHA256 → AES-256-GCM), keeps the scopes the host publishes (each presenter's view state, serialized) and exposes a small API (`bridge`, the default export) for UI components to render scopes and emit events.

It is the React counterpart of the Java (`remote.bridge.java`) and TeaVM (`remote.bridge.teavm`) bridges. Consumed by `remote.shell.react` (WDC Store application) and any other React shell on the same protocol.

> `packaging=pom` module — contains only TypeScript/React source code; it produces no JAR.

## Structure

```
src/
  bridge/
    ScopeCoordinator.ts       # Manages the WS session, dispatches events, distributes scope updates
    ViewScope.ts              # Holds one view's scope (getValues; setValues for a whole scope, patchValues merges a patch); calls forceUpdate()
    ChannelCrypto.ts          # Protocol version 2 primitives: ECDH P-256, HKDF-SHA256, AES-256-GCM; Web Crypto
                              # when available, @noble/curves + @noble/hashes + @noble/ciphers on plain HTTP
    DataSecurity.ts           # The current connection's handshake and key; ciphering waits for the key
    ClientStorage.ts          # ClientStorage contract + InMemoryClientStorage; secure entries use the "sec." prefix
    EncryptedLocalStorage.ts  # localStorage entries under "<syncNamespace>sec.", encrypted at rest
    FlushRequestContext.ts    # Connection lifecycle (handshake, bootstrap, refusal of the version), serialization
                              # and delivery of events to the host, the host's messages applied in order (and held
                              # while a navigation's loads are pending)
    ReconnectController.ts    # Linear backoff on WS reconnection: min(2000·n, 120000) ms
    ViewGarbageCollector.ts   # Cleanup of deallocated views
    types.ts                  # Shared types (BrowserScope, ViewProps, ...)
    constants.ts              # Protocol constants
    index.tsx                 # Public entrypoint of the bridge
  utils/
    Base64.ts                 # Base64 encode/decode
    UTF8.ts                   # TextEncoder/TextDecoder helpers
    LangUtils.ts              # General utilities (throttle, etc.)
test/
  conformance.test.ts         # Runs ../conformance/client/*.json against the bridge (fake WebSocket as the host)
  channel-crypto.test.ts      # The primitives, both implementations (RFC 5869 vector, ECDH, tampering)
  bridge-session.test.ts      # Queued requests, ciphering before the handshake, reconnection with a new key
  remote-host.ts              # The host's end for the tests: fake WebSocket, Node's crypto
  browser-globals.ts          # The browser globals the bridge reads, for running it in Node
```

## Integration with a React Shell

```tsx
import bridge from "@wdc/remote-bridge-react"

// Initialize the bridge: the namespace isolates this shell's client storage keys
bridge.configure("~rr:") // optional 2nd argument: { outdatedMessage } — the alert when the host refuses the version
bridge.registerComponents(BrowserView, LoginView, CartView /* , ... the shell's view components */)

// In a view component (registered under the scope's CLASS_ID; vsid is its instance id), firing event 1 of the login:
bridge.setFormField(vsid, "p.userName", userName)
bridge.setSecretFormField(vsid, "p.password", password) // ciphered when its request goes out
bridge.submit(vsid, 1)
```

## Pending Loads

A navigation whose loads are still on their way comes in a message with `uri` and `"pending": true` ([docs/bridge-skeleton-protocol.md](../../../../docs/bridge-skeleton-protocol.md) §9.3). The bridge holds it, with every message after it, until one comes without `"pending": true`, or `PENDING_HOLD_MS` (1000 ms) pass; then it applies them all, in order, in one drawing: the user keeps seeing the screen they were on, then sees the new one with its data. Everything in a held message waits — scopes, `uri`, storage, released views, the requests it answers (the "submitting" indicator stays meanwhile). A message with `"pending": true` and no `uri` is applied at once. When the connection ends, what is held is applied then, with the key of the connection it came on: the host counts it as delivered — its storage and the requests it answered must not be lost.

## Security

The bridge speaks **remote protocol version 2** ([docs/bridge-skeleton-protocol.md](../../../../docs/bridge-skeleton-protocol.md) §6), like the Java and TeaVM bridges:

1. **Session identity**: a tab with no `appId` asks the host for its own (`GET /api/session/init`), then keeps it in session storage, so an F5 reuses the same session; two tabs opened at once get two.
2. **Handshake, on every connection** (the first and each reconnection): the first and only message is `{"protocol": 2, "clientKey": "<Base64 SPKI of an ephemeral P-256 public key>"}`. Nothing else goes out — no request, no ping — until the host answers `{"protocol": 2, "serverKey": "..."}`; requests made meanwhile wait and go out after it, in order, in the bootstrap message (with the bootstrap `storage`, ciphered with the new key).
3. **Connection key**: `HKDF-SHA256(ikm = ECDH x-coordinate (32 bytes), salt = UTF-8 appId, info = "wdc-cube-remote/aes-256-gcm/v1")`, 32 bytes. No long-lived key exists on either side.
4. **Ciphered values** (storage in both directions, sensitive event parameters such as `p.password` via `bridge.setSecretFormField()`): AES-256-GCM, 128-bit tag, a random 12-byte IV per value, `Base64(IV ‖ ciphertext ‖ tag)`. A secret form value is kept as typed until its request goes out, and ciphered then with the key of the connection it goes on — one typed while the connection was down goes out with the next connection's key, never in plaintext. A storage value that does not authenticate is refused.
5. **Version refusal**: on `{"error": "unsupported-protocol"}` (or close `4002`) the bridge stops for good — it does not reconnect — and the browser view shows the alert "This page is out of date. Reload it to continue." (`scope.outdated` is set); its OK reloads the page.
6. **Navigation signature**: `sign` parameter on each intent, validated by the host.

Web Crypto exists only in secure contexts (HTTPS or localhost); over plain HTTP the bridge uses `@noble/curves`, `@noble/hashes` and `@noble/ciphers`, with identical parameters.

## Tests

An application that takes the bridge from its sources (an alias to `src/bridge/index.tsx`, as the WDC Store's React shell does) resolves the bridge's own dependencies (`@noble/*`) from this folder: run `npm install` here before building it (the shell's pom does).

```bash
npm install
npm test        # Vitest: the client conformance fixtures, the crypto (both implementations), the connection lifecycle
```
