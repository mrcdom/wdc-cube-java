# Bridge/Skeleton Protocol Specification — Remote Presentation (Host/Shell)

> **Status:** normative. This is the source of truth for the protocol used by the *thin* clients (web browser, desktop applications, and mobile applications) that remotely access the presentation layer on the server.
>
> **Purpose of this document:** to capture every wire-level detail — identity, security, authority over scopes, page and site storage, connection lifecycle, refresh flow — so that the protocol can be faithfully reimplemented in **any** technology, on both client and server, on any platform.
>
> The specification is **independent of language and UI library**: it describes the wire contract and the observable behavior, not an implementation. Where it mentions platforms (browser, desktop, mobile), it is because the protocol was designed with the requirements of those platforms in mind. The reference implementations (host and client shells) live in this repository under the remote presentation modules; where this document diverges from them, **the implementations prevail** — report the divergence.

## Table of Contents

1. [Conceptual Model and Roles](#1-conceptual-model-and-roles)
2. [Terminology and Identifiers](#2-terminology-and-identifiers)
3. [Session Identity — the `appId`](#3-session-identity--the-appid)
4. [Server Cryptographic Material](#4-server-cryptographic-material)
5. [Obtaining the `appId` (`GET /api/session/init`)](#5-obtaining-the-appid-get-apisessioninit)
6. [Security Handshake — the Connection Key (Protocol Version 3)](#6-security-handshake--the-connection-key-protocol-version-3)
7. [WebSocket Channel — Lifecycle](#7-websocket-channel--lifecycle)
8. [Message Format — Client → Server](#8-message-format--client--server)
9. [Message Format — Server → Client](#9-message-format--server--client)
10. [Event Codes and Close Codes](#10-event-codes-and-close-codes)
11. [Scope Serialization](#11-scope-serialization)
12. [Authority over Scopes and View Garbage Collection](#12-authority-over-scopes-and-view-garbage-collection)
13. [Navigation and URL Signing](#13-navigation-and-url-signing)
14. [Client Storage — Page and Site](#14-client-storage--page-and-site)
15. [Refresh (F5) Flow and Reconnection](#15-refresh-f5-flow-and-reconnection)
16. [Keep-Alive, Timeouts, Capacity, and Intervals](#16-keep-alive-timeouts-capacity-and-intervals)
17. [Cross-Platform Portability Notes](#17-cross-platform-portability-notes)
18. [Appendix — Literal Table of Constants](#18-appendix--literal-table-of-constants)

---

## 1. Conceptual Model and Roles

The protocol is analogous to a **Remote Desktop operating on the application's data layer** rather than on pixels. All logic — Presenters, scopes, business rules, navigation — lives in the **Host** (server). The **Shell** (client) is *thin*: it only renders serialized scopes and sends interaction events back.

| Role | Responsibility |
|---|---|
| **Host** | Holds the Presenter/Scope tree, processes events, performs navigation, serializes scope deltas, and is the **authority** over which views exist. |
| **Shell** | Establishes the session, performs the cryptographic handshake, renders scopes, emits user events, keeps local storage, reconnects after a drop. |
| **Bridge** | The code layer, on both sides, that speaks this protocol. On the client, a core reusable across UI platforms is desirable. |

**Fundamental invariants:**

- The Shell **never** contains business logic or navigation rules. It does not decide where to navigate; it **asks**, and the Host decides.
- Everything a view renders is a **scope** identified by an `instanceId` (vsid). The Host sends only the *dirty* scopes (delta).
- The Host is the **only** authority over the existence and identity of views. The Shell never invents vsids.
- A special, fixed view, the **Browser View** (vsid `7b32e816a191:0`), is the root of the shell and the channel through which navigation, alerts, and keep-alive travel. (The name "Browser" designates the root view that "browses" between places; it does not refer to a web browser.)

```mermaid
sequenceDiagram
    participant Shell
    participant WS as WebSocket /dispatcher/{route}
    participant Host
    participant P as Presenters + Scopes

    Note over Shell,Host: bootstrap → connection → handshake
    Shell->>WS: 1st message { protocol: 3, appId, clientKey }
    WS->>Shell: { protocol: 3, serverKey }  (both derive the connection key)
    Shell->>WS: { event:[] }  (+ storage bootstrap, ciphered)
    WS->>Host: onMessage (creates/retrieves app)
    Host->>P: initializes/retrieves session
    Host->>WS: { scopes:[ initial scopes ], uri }
    WS->>Shell: renders

    Shell->>WS: { requestId, event:["7eb485e5f843:3:1"], "7eb485e5f843:3":{formData} }
    WS->>Host: submit → syncs scope + event
    Host->>P: logic + navigation, marks dirty
    Host->>WS: { requestId, scopes:[ dirty only ], uri? , storage? }
    WS->>Shell: reconciles affected views
```

---

## 2. Terminology and Identifiers

| Term | Definition |
|---|---|
| **`appId`** | Session identifier. Signed format `part1.part2` (see §3). Goes in the handshake (§6), never in an address. |
| **route** | `part1` of the `appId`, alone. Goes in the WebSocket path, `/dispatcher/{route}`, and in a download's address, so that a proxy can take a session's requests to its instance. It opens nothing: without `part2` it is no session id. |
| **`vsid` (view scope id / instanceId)** | Identity of a view instance. Format `"<classId>:<n>"`, e.g. `7eb485e5f843:3`, `7b32e816a191:0`. `n` is the instance number. |
| **`classId`** | Identity of the view's *class*: the `CLASS_ID` (a 12-digit hex string) declared by the scope class the view draws. It is `parts[0]` of the vsid. |
| **Connection key** | The AES-256 key each WebSocket connection agrees on in its handshake (§6), with which sensitive values travel. |
| **Browser View** | Singleton root view of the shell. `classId = 7b32e816a191`, fixed vsid `7b32e816a191:0`. |
| **`p.path`** | formData field carrying the route (the application's query path) in navigation events. |
| **`"#"`** | Reserved field inside each serialized scope object, whose value is that scope's vsid. |

**vsid parsing rule inside an event:** an `event` item has the format `"<vsid>:<eventCode>"`. Since the `vsid` itself contains `:`, parsing uses the **last** `:` as the separator: everything before it is the vsid, the integer after it is the `eventCode`. E.g.: `"7b32e816a191:0:-1"` → vsid `7b32e816a191:0`, eventCode `-1`.

---

## 3. Session Identity — the `appId`

The `appId` is self-verifying (it carries its own signature), so the server detects forgery without consulting any storage.

**Formation (server):**

```
part1 = base62( 32 random bytes from a cryptographic generator )
part2 = sign( "session-id", part1 )
appId = part1 + "." + part2
```

Where `sign(purpose, text)` = `base62( first 16 bytes of HMAC-SHA256( signingKey, utf8_bytes(purpose + "\n" + text) ) )` (see §4). The purpose keeps what is signed for one use from passing for another: an address the server signed (§13) is never a session id.

**Validation (server, in the handshake):** the handshake's `appId` must be non-empty, have exactly one `.`, `part2` must equal `sign("session-id", part1)`, compared in constant time, and `part1` must be the route of the socket's path (§7.1). Otherwise → close with code `4001 reload_required`.

`part2` is the secret: it travels only inside the handshake, the first message of a connection, and never in a URL, where proxies, access logs and monitoring would record it. The route, `part1`, is in the URL; it finds a session, and opens none.

Without the server's signing key, it is impossible to produce a valid `part2` for a chosen `part1`.

---

## 4. Server Cryptographic Material

The server keeps **one** secret: the **signing key**, at least 32 random bytes, used with HMAC-SHA256 to sign the `appId` (§3) and the navigation addresses (§13).

- The application gives it to the host (`RemoteAppSecurity.withKey`). The WDC Store derives it from its JWT secret (HMAC-SHA256 of the label `wdc-store/remote-session-ids/v1` under the secret): a restart, and every instance with the same secret, accepts the ids and addresses signed before, and changing the secret changes it too.
- Instances that must accept each other's sessions share the same key.
- The server keeps **no** long-lived key for ciphering: each WebSocket connection agrees on its own key (§6).

---

## 5. Obtaining the `appId` (`GET /api/session/init`)

Every client obtains its `appId` from the init endpoint: a browser page whose tab holds none (its session storage keeps it across F5), and a desktop or mobile application. Each call answers another `appId`, so two pages that load at the same instant — a browser restoring its tabs — never share one; a value shared through the page, such as a cookie, could be read by both, and one would then take the other's session over (`4004`).

```
GET /api/session/init          (and also GET /{ctx}/api/session/init)
```

Anti-cache headers: `Cache-Control: no-cache, no-store`, `Pragma: no-cache`, `Expires: 0` (the host sends them for `/{ctx}/index.html` too). Responses:

- **Capacity reached:** HTTP `503` with body `{"error":"capacity_exceeded"}`.
- **Too many from one address:** HTTP `429` with body `{"error":"too_many_requests"}` and `Retry-After` in seconds, when the client's address asked for more than its share in the current minute (§16).
- **OK:** HTTP `200`, `Content-Type: application/json`, body:

```json
{ "appId": "<appId>" }
```

No cookie or authentication header is required for this call. A browser client that gets no `appId` (the host unreachable, full, or silent for 10 s) asks again, waiting longer each time (up to 30 s), and says so in the console at each try. It opens the WebSocket only once it has the `appId`: a page stopped meanwhile opens none.

---

## 6. Security Handshake — the Connection Key (Protocol Version 3)

Every WebSocket connection — the first one and each reconnection — starts with a handshake that agrees on a **key of its own**, by ephemeral ECDH. No long-lived ciphering key exists on either side, so a recorded connection cannot be deciphered later (forward secrecy).

### 6.1 The Messages

1. **Client → server**, the first message on the connection, with nothing else in it:
   ```json
   { "requestId": -1, "newPage": true, "protocol": 3,
     "appId": "<appId>",
     "clientKey": "<Base64 of the X.509 SubjectPublicKeyInfo of an ephemeral P-256 public key>",
     "path": "product?pr-id=42&sign=AbC123" }
   ```
   `requestId` is the last request the client saw answered (`-1` when none); `newPage` is `true` until one of the page's handshakes is answered (§15.3); `path` is the address the page is at; `appId` is the session's id (§3), which the socket's path names only by its route. A message with a `clientKey` is always a handshake.
2. **Server → client**, the answer:
   ```json
   { "requestId": -1, "protocol": 3,
     "serverKey": "<Base64 of the X.509 SubjectPublicKeyInfo of the server's ephemeral P-256 public key>" }
   ```
   Its `requestId` is the last request the host ran (`-1` to a new page, whose count starts again): the client drops its queue up to there and sends the rest again. If the server already holds a started session (a reconnection), the answer also carries the `uri`, every view whole, and `activeViews` (§15.3). It never carries `storage`: the changes go in the next message.
   The first message on the connection is that answer. One without a `serverKey`, with another `protocol` or without a `requestId` comes from no host the client can talk to: the client closes the connection, sends nothing on it, and connects again, as after a drop (§15.4). Only the refusal of the version below makes it out of date.
3. Only after that answer does the client send anything else, and it sends its first message at once: the requests that waited, or a keep-alive (§16) when none did, with the bootstrap `storage` (§14). A session the host makes on this handshake starts with that message.

**Version refusal:** a handshake without `"protocol": 3`, and any message on a connection whose handshake was not accepted, is answered with

```json
{ "requestId": -1, "error": "unsupported-protocol", "protocols": [3] }
```

and the connection is closed with `4002 unsupported_protocol` (§10.3). The client must not reconnect: it tells the user that the page (or the app) is out of date. A `clientKey` that is not a P-256 public key, and an `appId` that is missing, forged or of another route, is not answered: the server closes the connection with `4001 reload_required`. For a `clientKey` it cannot read, it also forgets the key of the session's connection before, so nothing more is ciphered with it; an `appId` it does not accept proves no session, and no session changes. A second handshake on the same connection naming another `appId` is closed the same way.

The version goes up only when the wire changes in a way the other side cannot read. Version 2 is version 1 with scope patches (§11.1): a version 1 client would read a patch as a whole scope and lose the fields it does not carry, so a host that sends patches refuses it. Version 3 is version 2 with the `appId` in the handshake and only its route in the path: a version 2 client names its session in the path alone, which a version 3 host no longer reads.

### 6.2 The Key

Both ends compute the same 32-byte key:

```
shared = ECDH-P256( own private key, peer public key )        -- the 32-byte x-coordinate
key    = HKDF-SHA256( ikm    = shared,
                      salt   = utf8_bytes(appId),
                      info   = utf8_bytes("wdc-cube-remote/aes-256-gcm/v1"),
                      length = 32 )
```

HKDF is that of RFC 5869 (extract, then expand). The key is an AES-256 key for the rest of the connection; a reconnection agrees on a new one.

### 6.3 Ciphered Values (AES-GCM)

Sensitive values travel ciphered: storage values (§14), in both directions, and sensitive event parameters (e.g. `p.password`, §8).

- Transform: **AES-256-GCM**, **128-bit tag**, no additional data.
- **Every value has its own random 12-byte IV**, sent in front of it.
- Wire encoding: `Base64( IV(12) ‖ ciphertext ‖ tag(16) )`, standard Base64 with padding.
- A value that does not authenticate — tampered, or ciphered with another connection's key — is refused.

### 6.4 Cryptography in the Browser (Secure Context)

**Platform requirement (browser):** the browser's native cryptography (Web Crypto) is only available in a **secure context** (HTTPS or `localhost`). Over plain HTTP, the client provides its own implementation of the primitives (P-256 ECDH, HKDF-SHA256, AES-256-GCM), with **identical** parameters. Outside the browser, the client uses the platform's cryptographic library, or its own implementation of a primitive the platform lacks.

### 6.5 What the Key Protects, and What TLS Must

The ECDH exchange is not authenticated: neither end proves who it is while agreeing on the key. It protects against a **passive** observer — one who records the traffic, now or to read it later — but not against an **active** attacker between the two, who could agree on a key with each side. Against that, the channel relies on TLS (`wss://`), which authenticates the server. In production the host is served over HTTPS only, and it can refuse every upgrade that did not arrive over TLS (§7.2, `requireTls`).

---

## 7. WebSocket Channel — Lifecycle

### 7.1 Endpoint

```
ws(s)://<host>/dispatcher/{route}          (and /{ctx}/dispatcher/{route})
```

- The scheme derives from the originating transport: `http→ws`, `https→wss`.
- `route` is `part1` of the `appId` (§3): base62, at most 64 characters; a path with anything else is closed with `4001 reload_required`. The whole `appId` travels only in the handshake (§6.1). No custom header or cookie is needed.
- **Before the upgrade** the host checks the request (`UpgradePolicy`, in `remote.backend.javalin`), and refuses it with HTTP `403`, opening no socket:
  - an `Origin` header that names neither the request's own host (same host and port) nor an origin the application allows — a page of another site cannot open a session's socket in the user's browser; a request without `Origin` (a desktop or mobile client) passes;
  - with `requireTls` on, a request that did not arrive over TLS: neither an `https` scheme nor an `X-Forwarded-Proto: https` from a trusted proxy. A client on the loopback address always passes, for local development (§6.5).
- **Subprotocol:** the client may open with the `"wdc"` subprotocol; the server does not require it. Recommended, not mandatory.

### 7.2 Server Side — Behavior

The behavior below is the `RemoteDispatcher`'s (`remote.backend`), which knows no transport: it sees each socket as a `WebSocketConnection` (an id, `sendText`, `close(code, reason)`, the client's address). The WebSocket route of a given server adapts its sockets to it: `DispatcherController`, in `remote.backend.javalin`, for Javalin.

The server keeps a map of active handlers per route. Each handler holds the route, the `appId`, the current connection, that connection's internal identifier, and the key the connection agreed on (none until its handshake).

- **onConnect:** checks that the path is a route, and waits for the handshake: a socket that sends none in **10 s** is closed with `1008 handshake_timeout`, and nothing of it is kept. A message before the handshake is refused (§6.1), and the socket goes on waiting.
- **On the handshake:**
  1. Validates the `appId` (non-empty, signature checksum, its route the path's — §3). Failure → close with `4001 reload_required`.
  2. Finds or creates the session handler.
  3. Registers the connection as active and forgets any key of a previous connection — this one agrees on its own — in one step with the handshake's check (below).
  4. Detaches the connection it replaced from the session's application, if that one was attached, and closes it with `4004 session_replaced` (§10.3): nothing more is written to it, a page still open on it stops and says so instead of staying silently frozen, and a session whose connections are all gone expires (or is released) as one whose client went away.
  5. Enables automatic pings every 15 s.

- **onMessage:** ignores a message from a connection a newer one replaced. On a connection without a key, the message is the handshake (§6): it is answered, the key is derived, and if the session's application already exists it gets the new key, is reattached, and is **reinitialized for reconnection** (§15); one another connection is still making (a page reloaded while its first message is carried out) is answered as one not made yet, and the client's next message, waiting for the making, attaches the connection and is answered with the screen. A handshake completes only while its connection is still the session's, in one step with a newer connection's taking over: the handshake of a replaced connection, still under way, never puts its key or its socket in place of the newer one's. Afterwards, it creates/retrieves the session's application (handing it the connection key and the connection on creation), extends the session's life, and processes the request (§8). Making a session only records where it starts; its first navigation runs with its first answer, outside the making, so another connection never waits on it for a navigation, and one that fails releases the session and closes the socket with `1011`. **The message a session is made from is answered, not carried out:** the session was made from the address in it (§15.3), so its events — aimed at views of a session that no longer exists — are not run; it is answered with its `requestId`, as a request carried out, and the client stops waiting for it. A message does not attach its connection to an application that already exists — the handshake did: a message of a replaced connection, still being handled when the reconnection's handshake comes, would otherwise put the dead connection back in place of the live one, and the answers would go to it.

- **What the client gets wrong is discarded, not failed on.** A message that is not one of the protocol's (`RemoteProtocol.malformed`: not one JSON object, no valid `requestId` — `-1` only in a handshake —, an `event` that is not a list of strings, a `newPage` that is not a boolean, a `clientKey` that is not a string) is discarded with one warning in the log; so is an `event` item out of the `"<vsid>:<integer>"` shape, a view's formData that is not an object, an event code the view does not handle, and a form value its action cannot convert. The session goes on and its user sees no alert — nothing failed on the server. An error alert (`-1`, §10.2) is left for what does fail there.

- **Every message is counted** (`RemoteApplicationRegistry.onMessage`, the host's metrics): one not carried out is a failure — one discarded as unreadable, a handshake refused for its version or its key, a message before an accepted handshake, a session full —, and so is one whose handling fails; a client that drops while it is answered is not.

- **onClose:** disables pings. If the closing connection is **not** the active one (the typical F5 case, in which a new connection replaced the old one), the close is **ignored**, so as not to bring down the freshly reconnected session. Otherwise, it removes the handler and detaches the connection from the application — only that connection: one a reconnection attached meanwhile stays; if then no connection holds the session (it may hold none already: this connection replaced the attached one and closed before its handshake) and the session is **not** authenticated **or** the server is in immediate-release mode → releases the session. A close, the expiry sweep and a client gone to another instance release a session through one step that claims it — together with a connection attaching — takes it out of the registry and releases it: at most one of them releases it, and a reconnection never attaches to a session being torn down. A connection takes the session's handler over (onConnect) and a close removes it in one atomic step each, so a close that comes while a reconnection is taking over is either before it or after it, never between.

- **onError:** an error of the connection itself never alerts the session's user — nothing failed in the session, and the connection closes. Its input or output failing (`IOException`: a closed channel, a broken pipe, a reset), as when the client drops in the middle of a response, is routine and logged at debug; a protocol error of the client (a frame too large, invalid UTF-8) or the idle timeout is logged as a warning.

### 7.3 Client Side — State Machine

Phases:

1. **Bootstrap** — obtains the `appId` (§5).
2. **Connecting** — opens the WebSocket.
3. **Handshake** — sends its key, waits for the server's, derives the connection key (§6). On the first connection, requests made meanwhile wait; after a drop, a view's events are refused until the answer (§15.4).
4. **Connected** — sends its first message at once (the requests that waited from the first not answered, or a keep-alive), with the bootstrap `storage`; receives the push; operates.
5. **Reconnecting** — on a drop, applies backoff and reconnects (§15).

A reusable client core must offer, at a minimum: waiting for the next message, or waiting for the response correlated with a specific `requestId` — discarding intermediate messages (whose scopes **have already been applied** to the local scope map before enqueueing, which makes discarding safe). Recommended response and connection timeout: **10 seconds**.

---

## 8. Message Format — Client → Server

Every message is **one JSON object**. Recognized fields (all optional, combinable):

| Field | Type | Meaning |
|---|---|---|
| `requestId` | integer, 0 to 2^53−1 (`-1` in a handshake) | In every message. Monotonically increasing id; the page numbers from `0` again when it loads. Requests with `requestId <= lastRequestId` are not run, nor answered; a message without a valid one (absent, not a number, not whole, out of range) is **discarded**; a value out of range is never rounded, which would take it for a larger id than any to come. The handshake carries the last one the client saw answered. |
| `protocol`, `clientKey`, `path`, `newPage` | `number`, `string`, `string`, `boolean` | Only in the handshake, the 1st message of a connection (§6). |
| `event` | `string[]` | List of events, each item `"<vsid>:<eventCode>"`. Repeated items are counted. |
| `"<vsid>"` | `object` | For each vsid present as a top-level key, the value is that view's **formData** (client→server synchronization). |
| `storage` | `object` | Client storage bootstrap (§14), with `session` / `persistent` / `persistent-secure` sub-objects. |
| `locale` | `object` | The client's language and time zone, `{"language": "pt-BR", "timeZone": "America/Sao_Paulo"}`: a BCP 47 tag, and an IANA zone or an offset (`-03:00`). In the first message after each handshake, and again in the next message after either one changes; never in the handshake. A value the client does not know is left out, and so is the field when it knows neither. The host gives them to the application before anything else in the message runs; a value told alone changes that one. They are the client's input, used for what it is shown, never for what it may do (ADR 0101). |

**formData convention:** presenter method parameter fields are prefixed with `p.` (e.g. `p.path`, `p.productId`, `p.password`); direct fields carry no prefix. Sensitive parameters (e.g. `p.password`) are ciphered with the connection key (§6.3) when their request is sent — with the key of the connection it goes on, so a value typed while the connection was down is ciphered with the next one's key; the server deciphers them where the scope declares the value ciphered (`FormParam.ciphered("p.password")`, through the application's `decipherClientValue`).

### 8.1 Examples

**Handshake — the first message of every connection (§6):**
```json
{ "requestId": -1, "newPage": true, "protocol": 3, "appId": "3kTq9VxZ….Q7mLp2…",
  "clientKey": "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE...", "path": "product?pr-id=42&sign=AbC123" }
```

**The first message after the handshake answer** — the requests that waited, or a keep-alive when none did — carries the bootstrap `storage`, ciphered with the connection key, and the client's `locale`. A host that no longer has the session — released when the connection dropped, expired, or held by another instance — makes it again from that message: at the Browser View's `p.path` in it (the page's start), or else at the handshake's `path` (followed only when signed), instead of at the root. A host that still has the session compares the `storage` with its own copy (§14).

**Start / initial route (event `-1` on the Browser View):**
```json
{
  "requestId": 1,
  "event": ["7b32e816a191:0:-1"],
  "7b32e816a191:0": { "p.path": "product?pr-id=42&sign=AbC123" }
}
```

**History navigation (event `-2`):** identical to the previous one with the eventCode changed to `-2`.

**View event submit (e.g. changing the quantity of a cart row, eventCode `2` on a `CartItemScope` view, classId `c8a1f0e2b7d4`):**
```json
{
  "requestId": 7,
  "event": ["c8a1f0e2b7d4:5:2"],
  "c8a1f0e2b7d4:5": { "p.quantity": 2 }
}
```

An event with no parameter (e.g. the cart's checkout, eventCode `1` on the `CartScope` view, classId `7eb485e5f843`) carries only the `event` item: `{ "requestId": 8, "event": ["7eb485e5f843:3:1"] }`.

**Keep-alive** (event `2` on the Browser View, with a request id of its own):
```json
{ "requestId": 9, "event": ["7b32e816a191:0:2"] }
```

---

## 9. Message Format — Server → Client

### 9.1 Response / Scope Push Envelope

A JSON object. Fields (all optional). The envelope is **not sent** if it is empty (`{}`).

| Field | Type | Meaning |
|---|---|---|
| `requestId` | 64-bit integer | In every message: the last request the host ran (a background flush included). To a handshake, the higher of that and the handshake's own (`-1` to a new page). |
| `storage` | `object` | Client storage delta (§14). Per scope → per key → encrypted value (`b64Cipher`) or `null` (removal). |
| `uri` | `string` | Current navigation fragment/hash (with the `sign` parameter). Sent when navigation happened or the fragment changed. |
| `scopes` | `object[]` | Array of serialized *dirty* scopes, each whole or as a patch of what changed (`"~": true`). Each object has `"#"` = vsid (§11). |
| `pending` | `boolean` | `true`: loads the screen started are still on their way, and their answers will come in later messages (§9.3). `false`: in the first message after the last of them, which may carry nothing else. Absent otherwise. |
| `fileRequests` | `object[]` | Files the presenters asked to read, among those the client offered in its events (§9.4). |

**Example:**
```json
{
  "requestId": 7,
  "storage": { "persistent": { "authToken": "k8s2...==" } },
  "uri": "cart?sign=AbC123",
  "pending": true,
  "scopes": [
    { "#": "7eb485e5f843:3",
      "rowsViewIds": [ "c8a1f0e2b7d4:5" ],
      "total": 99.8 },
    { "#": "c8a1f0e2b7d4:5", "~": true,
      "quantity": 2 }
  ]
}
```

Notes:
- Before taking the dirty scopes, the server consolidates the derived state of all presenters once (`commitComputedState`), in a turn of the actions — it is the presenters' code — so that what it changes goes in the same message. When an action outside a message holds the turn (a load's answer), the write does not wait for it: what changed goes at once, and the derived state goes in a write after the action. Not while a request's events are being carried out: a write then (the immediate flush that shows an action's progress, such as a sign-in's `loading`) may come with a navigation halfway, with no root presenter yet, and the browser would let go of every view; the request's own response computes it once the events are done.
- A write runs whole in a turn of the actions when the turn is free; only when an action holds it does the write go at once, outside it, without the derived state.
- The address (`uri`) is the one the application published, read and signed in the turn at the end of an action and of a navigation's commit or rollback: a write never reads it from the presenters. A message carries it when it was published since the last one that did, even if it is the same.
- While a navigation is under way (one an action outside the request runs), an answer carries no screen: no `scopes`, `releasedViews`, `activeViews` or `uri`. A message built while a navigation started, even one that already ended, does not go: what it held is owed again, and an answer goes again without the screen.
- A view born while another's scope is being written (the scope of a child presenter, a segment, a row, requested for the first time) goes in the **same** response, whole: the already-written scope references it.
- A dirty view whose patch would carry no field (nothing it shows changed since its last write) is left out.
- A structure a scope carries (a record, or a class with public fields) goes whole and replaces the one before: a null field of it is left out, since a `null` in it says nothing. Only at a scope's top level does a `null` in a patch clear a field.
- A scope's error lives **inside** its fields, not in the envelope: `"error": {"code": 3, "message": {"key": ..., "args": {...}}}`, absent from a whole scope while there is none, and `"error": null` in a patch that clears it.

### 9.2 Control Fields

Any message may carry them, after `scopes`:

| Field | Type | Meaning |
|---|---|---|
| `serverKey`, `protocol` | `string`, `number` | In the answer to a handshake (§6). |
| `releasedViews` | `string[]` | vsids of views released since the last message (*eager* GC on the client). |
| `activeViews` | `string[]` | Snapshot of **all** live views, in the answer to a handshake on a started session, or in the answer that starts a session made again for a page that is not new (§15.3) — what went to the dead connection, the views it released among them, may never have arrived. |

### 9.3 Pending Loads

A presenter may load off the turn of the actions (`Delivery`): the screen goes out at once, and the load's answer comes later, in a background flush. While any is on its way, every message says `"pending": true`; the first message after the last one is answered says `"pending": false`, even when nothing else changed.

A client **holds** a navigation's message that says more is coming — one with `uri` and `"pending": true` — and the messages after it, until one comes without `"pending": true` or `1000` ms have passed; then it applies them in order, in one drawing. The user keeps seeing the screen they were on and then sees the new one with its data, instead of the new one empty for a moment. A message with `"pending": true` and no `uri` (an action on the same screen) is applied at once. Holding is the client's choice: a client that ignores `pending` draws the same screens, the new one first without its data.

### 9.4 Files

**Upload.** A form value that carries files the user chose is a list of what the client says of each: `[{"id": "c1", "name": "cat.png", "size": 52113, "type": "image/png"}]` (at most 100). The id is the client's own, unique in its connection; the rest is a claim, which the presenter may refuse before any byte travels. The client keeps each file until it sends it whole.

When a presenter reads a file, the host's next message carries `"fileRequests"`. A handshake's answer never does (the client reads them with the key it gives): they wait for the message after it. A request whose message did not go out (a navigation under way, a write that failed) goes in the next one; each read is asked once in a message that went.

```json
{ "requestId": 9,
  "fileRequests": [ { "request": 3, "id": "c1", "limit": 2097152 },
                    { "request": 4, "id": "c2", "limit": 4096, "head": true } ] }
```

- `request`: the host's number for this read, never repeated in the connection.
- `limit`: the most bytes the host takes. A file larger than it is refused; with `"head": true` only the first `limit` bytes are asked, and the file is kept.

The client answers each request at once, also while it holds a pending message (§9.3), one file after the other, in **binary** WebSocket frames on the same connection:

```
[4 bytes: header length, big-endian] [header: UTF-8 JSON] [bytes]
```

| Header | Meaning |
|---|---|
| `{"request": 3, "last": false}` | A piece of the file, the bytes after the header. Pieces are 32 KiB. |
| `{"request": 3, "last": true}` | The last piece (it may carry no byte). |
| `{"request": 3, "failed": "tooLarge"}` | Refused: `tooLarge` (more than `limit`), `unreadable` (the client could not read it) or `gone` (the client holds no file with that id). |

The host cuts a read whose bytes pass the limit, and fails one whose connection drops before its last piece; the presenter's read fails with the reason. A binary frame of a request the host did not make, or whose read already ended, is ignored. The client sends a file's pieces only on the connection whose message asked for them, and only while it is the page's: a piece ready after that socket dropped goes neither on it nor on the next one (the host failed that read), and the file stays kept, for a request on the new connection. Binary frames are not ciphered: they travel only on the connection the handshake proved (§6), over TLS.

**Download.** A file a presenter offers goes in a scope field as:

```json
{ "name": "receipt-12.txt", "type": "text/plain; charset=utf-8",
  "url": "download/d7?exp=1798200000&sig=Qm9g...", "inline": true }
```

- `url` is relative to the session's dispatcher address, `<ctx>/dispatcher/<route>/`, so the routing that takes a session's socket to its instance takes its downloads there too.
- `sig` is `sign("download", appId + "\n" + id + "\n" + exp)` (§18), `exp` in seconds since the epoch: an address signed for one session is no address in another. An address lives one hour; a session offers at most 100, the oldest going first.
- `inline` (absent when false): open the file instead of saving it.
- The answer to `GET <url>` carries `Content-Disposition: attachment` (or `inline`) with the name, `X-Content-Type-Options: nosniff`, `Content-Security-Policy: sandbox; default-src 'none'` and `Cache-Control: no-cache, no-store`. A wrong signature, an expired address or an unknown session or id is `404`.
- A field the presenter declares as a download to save at once (`downloadProp()`) is emptied by the host once its file is fetched, and goes out as `null`: a client that draws it again, a reconnection included, saves nothing twice.

---

## 10. Event Codes and Close Codes

### 10.1 Browser View Event Codes (`classId 7b32e816a191`)

| eventCode | Method | Semantics |
|---|---|---|
| `-1` | `onStart(path)` | Boot / initial route. Reads `p.path`, navigates, and resends all views. A navigation that fails is the application's unexpected error, and the views still go. |
| `-2` | `onHistoryChanged(path)` | History/hash change (back/forward). Reads `p.path`, navigates. A navigation that fails is the application's unexpected error, as a failed event's. |
| `1` | `onAlertOk()` | Confirms/dismisses the current alert. |
| `2` | `onKeepAlive()` | The keep-alive: extends the session's life (§16). It is no step of the user's: it runs as it comes, without waiting for the turn of the actions, and publishes no address. |

Events of regular views use codes `>= 0` defined by each view. Negative eventCodes are reserved for the protocol. On the server, each code is that of an event the scope declares as the value of a final field, with the form data names it reads (`public final EventOf<Long> onOpenReceipt = eventOf(1, FormParam.asLong("p.purchaseId"));`), and the presenter binds on the field itself (`purchases.onOpenReceipt.bind(this::onOpenReceipt)`); a code the scope does not declare, an event no presenter bound, or a value that does not decode is an error of the client. An application may generate its clients' constants from these declarations (the store does: `GenerateViewContract`). A field of a form (`FieldProp`) travels in the same form data: one that goes with the next event (`field(...)`) is a value the client keeps for the view and sends with the page's next event, of any view, and the host applies it before it runs that message's events; a live one (`liveField(code, ...)`) is a silent event with its code and the value. Nothing in the message is new for them. The client's writer also keeps the value as the view's state of the field (ADR 0127), so a value the host writes back is compared with what was typed.

### 10.2 Alerts (Browser View Fields)

The Browser View scope may carry a server-commanded alert, `alertMessage: {"id": <code>, "args": [<string>...]}`, absent (or `null` in a patch) when there is none:
- `id`: `-1` = unexpected error; any other code is the application's.
- `args`: the arguments. For the unexpected error, at most one: the cause's message, as the server has it; the client words the alert in its user's language (with the cause, or without it when there is none). What failed and the stack trace stay in the server log. An application's own alert brings its text as its first argument.

With an `alertMessage`, the client shows the alert and, when it is dismissed, fires event `1` (`onAlertOk`) on the Browser View, which clears it. The same alert shown again comes as the same value again (the field is drawn again alone, ADR 0056): the client shows it each time the Browser View's scope brings it.

### 10.3 WebSocket Close Codes

They use the range reserved for applications (`4000–4999`):

| Code | Reason | Expected client action |
|---|---|---|
| `4001` | `reload_required` | Invalid/forged `appId` (or one not of the path's route), a path that is no route, or a handshake with an invalid `clientKey`. The client **must** discard the persisted `appId` and reload/restart to obtain a new `appId`. |
| `4002` | `unsupported_protocol` | The handshake did not carry a protocol version the server speaks; it was answered with `{"error": "unsupported-protocol", "protocols": [...]}` (§6.1). The client **must not** reconnect: it tells the user the page (or app) is out of date. |
| `4003` | `capacity_exceeded` | Server at its session limit, or the client's address at its share of the sessions (§16). Equivalent to the init endpoint's HTTP `503 {"error":"capacity_exceeded"}`. The client reconnects as after any drop, waiting longer each time. |
| `1011` | `session_not_made` | The session could not be made from the message, or its first navigation failed. The client reconnects as after any drop, waiting longer each time; its next bootstrap, with its storage and the address it is at, makes the session again. |
| `1008` | `handshake_timeout` | The connection sent no handshake within 10 s of opening. The client reconnects as after any drop. |
| `4004` | `session_replaced` | Another connection took the session over — a duplicated tab, another window, the same page reloaded (§7.2). The client **must not** reconnect, which would take the session back from the other: it stops and tells the user that the page was opened elsewhere, to be reloaded to continue there. |

A client acts on a close code only when it comes on its **current** connection: one it let go of already — dropped and replaced by a reconnection — may be closed late by the server, and what it says is about no page.

---

## 11. Scope Serialization

A scope is the view state a presenter publishes for its view; it travels as a JSON object. The **observable contract** is:

- The object injects `"#"` as its **first** field, value = `instanceId` (vsid).
- Boolean fields are **always** present (even when `false`).
- `null` (non-boolean) fields are **omitted**.
- A field whose value is **another scope** (that of a child presenter, a segment) is serialized as `"<name>ViewId": <vsid of the view that draws it>`; a list of scopes (rows), as `"<name>ViewIds": [vsid, ...]`, in order. This is how references between views become pointers by id. E.g.: `contentViewId`, `productsPanelViewId`, `rowsViewIds`.
- Actions (`Action`, `ActionOf`, `ActionOf2`, `ActionOf3`) do not appear on the wire: the client fires them by event code.
- Top-level strings are included **only if they are not empty/blank** (blank strings are omitted at this level).
- Numeric fields are always included.
- A day, a moment and a time are one **ISO-8601** text each, the seconds always written (`IsoText`): `2026-12-29`, `2026-12-29T09:30:00`, `09:30:00`; the fraction only when it is not zero, and a moment with an offset carries it (`Z` for UTC). The generated contract types them (`IsoDate`, `IsoDateTime`, `IsoTime`).
- An enum is its constant's name (`"ERROR"`); the generated contract types it by its constants.
- A marked field's mark goes beside it as a prop of its own, `"<name>Error"` (a `Message`), absent when there is none.
- Nested values (inside objects and arrays): objects → JSON object; lists → JSON array; scalars → direct values; nested strings are **not** filtered for emptiness.
- Every prop a scope declares goes; what a presenter keeps for itself is no prop of the scope, and does **not** appear on the wire. In a nested object, a `transient` field does not either.

**instanceId formation:** `"<classId>:<n>"`, where `classId` is the `CLASS_ID` declared by the scope's class. The Browser View is fixed at `7b32e816a191:0`. Other views use an incremental counter starting at `1`.

### 11.1 Whole Scopes and Patches

A scope goes **whole** the first time its view is written, and **as a patch** afterwards: only what changed since the view's previous write. A patch is marked by `"~": true`, right after `"#"`:

```json
{ "#": "c8a1f0e2b7d4:5", "~": true, "quantity": 3, "note": null }
```

**What a patch carries (server):**
- Each observed field (`Prop`) changed since the previous write of the view. A prop written without asking for a redraw (`setSilently`: what the client itself typed) does not count as a change.
- Every field that is **not** a prop: nothing tells when such a field changed, so each write carries it.
- A field the whole scope would **omit** — `null`, a blank top-level string, a segment no longer held — goes as `null`, under the name it would have gone by (`"note": null`, `"contentViewId": null`, `"rowsViewIds": null`).
- The rules of the whole scope hold for each field it carries (booleans, numbers, dates, `<name>ViewId(s)`).

**When the scope goes whole again (server):**
- the first write of a view (a scope that comes back to the screen gets a new view, and goes whole);
- the presenter asks for a redraw of the whole scope (`update()`: something changed that no prop holds; a prop drawn again with `touch()` goes alone, in a patch);
- the client may have lost or misread what it had: a reconnection (§15.3), a start (`onStart`, event `-1`), an event to a vsid the server does not know (§12).

The server takes the change clock **before** reading the values it writes: a change that the write misses is stamped after it, and goes in the next one. A write may carry a value twice; it never misses one.

**Client-side application semantics:**
- A scope **without** `"~"` **fully replaces** the previous scope of that vsid (total replace).
- A scope **with** `"~": true` is **merged** into it, field by field: a field it carries replaces the one before; a `null` removes it; a field it does not carry stays as it was. A patch for a vsid the client does not have is applied to an empty scope.
- The client indexes by vsid; `"#"` and `"~"` are not fields of the view's scope (`values` in the client's `ViewBinding`).

---

## 12. Authority over Scopes and View Garbage Collection

The **server is the authority** over which views exist. The client never creates vsids.

**On the server:**
- A `vsid → view` map is the authoritative list. Every view is registered when created.
- **Input validation:** when processing formData/events, the server only accepts vsids that exist in that map. An unknown vsid:
  - in scope synchronization: is ignored;
  - in an event: the server resynchronizes **all** views at the end of the dispatch, to correct the out-of-sync client. This neutralizes forgery attempts.
- **Dirty tracking:** marking a view as dirty enqueues it for flushing (immediately while processing a submit; otherwise in the background flush every ~50 ms). What the view writes then is its scope whole, or a patch of what changed since its previous write (§11.1).
- **Delta collection:** the server atomically takes the dirty views to serialize into `scopes`.
- **Release:** when a view is removed, its vsid is enqueued and sent as `releasedViews` in the next message, after its scopes.

**On the client (view garbage collector):**
- Keeps the set of currently **mounted** views (rendered in the UI tree). The server is the authority on what lives: the client collects on no timer of its own.
- `released(releasedViews)`: each vsid is removed from the local map now or, when it is mounted, as soon as it leaves the UI tree.
- `active(activeViews)`, after a handshake on a started session or in the answer that starts a session made again: every vsid **not** listed is released as above.
- `sent(vsid)`: a view the server sends is alive, whatever it said before (a session made anew hands out the ids of the one before). The Browser View is never removed.

---

## 13. Navigation and URL Signing

Navigation is **server-driven** and the URL is **signed** to prevent the client from forcing places it was not granted.

**Emission (server → client):** when updating the history, the server builds the intent (place + parameters), computes `sign = sign("address", intent.toString())` (§3: HMAC-SHA256 with the signing key, 16 bytes, Base62), injects the `sign=<...>` parameter into the intent, and sends the result in the `uri` field. The address is the name of the deepest place plus its query string (`CubeIntent.toString()`), e.g. `product?pr-id=42&sign=AbC123`.

**Reception (client → server):** the client navigates by sending `p.path` (the URI with `sign`) via events `-1`/`-2` on the Browser View. The server:
1. Parses the path and **removes** the `sign` parameter (the received signature).
2. Recomputes `expected = sign("address", intent.toString())` and compares it in constant time.
3. If the received signature ≠ expected → the URL was tampered with: the client's intent is **discarded** and the server navigates to its current state instead (the last place with the parameters the presenters publish; the root place when there is none), forcing a history update. This way, the client cannot forge navigation to arbitrary unsigned parameters/places.

**Reflection in the history (browser):** the `uri` field is applied to the browser history as a hash (`#`): *replace* on the first URI response, on navigation coming from back/forward, and on the first address after a Back or Forward made while the page was not connected (§15.4); otherwise one entry per step of the user's: a step is a request of the user's, ended by the message that answers the first of them still open; its first new address is a *push*, and its later ones (an action's progress, then its answer) *replace* that entry. A dropped socket ends the step. An address that comes with no step running is a *push*. An address the application marks to take the place of the current entry (`CubeKeys.flipReplacing()`, `CubeApplication.replaceHistoryEntry()`) comes with `"uriReplace": true` and is a *replace*, whatever the step; when it is the address of the entry the current one was made from (each *push* keeps the addresses of the entries before it, the last 32, in `history.state.trail`), the client goes back to that entry (`history.back()`) instead, and the `popstate` that brings, finding the page at its path, sends nothing. An address marked to take the place of the entries back to where a place began (`CubeKeys.flipReplacing(upTo)`, `CubeApplication.replaceHistoryEntries(upTo)`) also comes with `"uriReplaceUnder"`, the names of the places under `upTo`: the client counts the entries at the end of the trail whose place (the address's text before `?`) is one of them, then goes back to the entry before them when it is the address (`history.go(-(n + 1))`), or to the earliest of them (`history.go(-n)`) and, at its `popstate`, writes the address there; neither `popstate` tells the host anything (ADR 0114). While that step is on its way, an address the host gives waits for it and is the one written in the entry it lands on: the page never writes in the entry it is leaving, and a second replace goes no further back than the first; an address equal to the one it lands on is no address of the user's step: it makes no entry, and the step's next address is a new entry. `uriReplaceUnder` is a list of texts; anything else names no place. The host sends the flag with the first address it writes after the mark, a redirect inside the marked navigation included. The shell derives the initial route from the URL hash at boot.

---

## 14. Client Storage — Page and Site

This is the most subtle point of the specification. The model has **two scopes**, each with a **secure variant**, resulting in **three scopes on the wire**:

| Wire scope | Conceptual name | Lifetime | Backing (browser) | Backing (desktop/mobile, suggested) |
|---|---|---|---|---|
| `session` | **Page storage** | Survives F5; does **not** survive closing the tab. | browser session storage | per-session memory |
| `persistent` | **Site storage** | Survives reload and closing the tab/app (per origin/installation). | browser local storage | per-app file/preferences |
| `persistent-secure` | **Site storage (secure)** | Same as `persistent`. | browser local storage, encrypted at rest with a dedicated key | the platform's secret vault (e.g. Keychain on macOS/iOS, KeyStore on Android) |

**Invariant rules:**

1. **Every value traveling over the WebSocket is encrypted** with the session AES-GCM key (`b64Cipher`), **regardless of scope**. The `secure` variant does **not** change in-transit encryption — it is only a **hint** for the client to use a better-protected backing store **at rest**.
2. In the browser, a `persistent-secure` value ends up encrypted **twice** with different keys: at rest (dedicated local storage key) and in transit (the connection key, §6). They are orthogonal. At-rest encryption is a client detail, outside the wire contract.
3. There is no `session-secure` in the protocol — only `session`, `persistent`, `persistent-secure`.

**Isolation (storage namespace):** every key is prefixed by a `storageNamespace` in the format `~<shellId>:` (e.g. `~rr:`). The `~` marks the key as synchronizable; `<shellId>:` isolates one shell's data from the others in the same origin/installation. The prefix is **removed** when building the map sent in the bootstrap, and only keys with that prefix go into the bootstrap.

**Bootstrap (client → server):** in the first message, the client collects all keys of each scope, **encrypts each value** with `b64Cipher`, and builds:
```json
"storage": {
  "session":            { "key": "<encrypted value>" },
  "persistent":         { "key": "<encrypted value>" },
  "persistent-secure":  { "key": "<encrypted value>" }
}
```
Empty scopes are omitted; if everything is empty, the `storage` field is omitted. The client sends it in the bootstrap of **every** connection, the first and each reconnection. Purpose: to allow the server to **restore the user's session** (e.g. auto-login via a persistent token).

> Server note: when loading the bootstrap, the `persistent` and `persistent-secure` scopes are both read into the **same** in-memory persistent storage on the server, which remembers which keys are secure. Tampered values that fail to decrypt are silently ignored.

**Reconciliation (server, on a reconnection):** a delta written to a connection that was going away may never have reached the client. A server that still has the session therefore compares the bootstrap's `storage` (none = the client holds nothing) with its own copy, scope by scope, and sends the difference in its answer: a value the client lacks or holds otherwise goes again, a key the client holds and the server does not is removed (`null`). A delta already pending stays as it is. Only the bootstrap is compared; a later message carries no `storage`. A session made from a message that was not its connection's bootstrap (its making failed on the bootstrap, say) does not know what the client holds: its next bootstrap gives it the client's values for the keys it has not written, and removes nothing.

**Delta (server → client):** in any response, the server may command a write/removal:
```json
"storage": {
  "persistent": { "authToken": "<encrypted value>", "oldKey": null }
}
```
For each entry: non-empty string value → the client **decrypts** it (`b64Decipher`) and stores it; `null`, an empty string or a value that is not a text (a number, an object) → the client **removes** the key, deciphering nothing. The client keeps a message's delta when it draws that message, after its scopes — a message held for its loads (§9.3) when the hold is released —, not as it arrives, so what the page keeps never runs ahead of the screen it shows. This way the server controls writing and removal in any of the three scopes. A value the server writes or removes goes out as soon as it can, as a changed view does: with the next answer, or, when no message is being answered, with the next flush. The keys a browser client keeps for itself in the session storage (the tab's session id, the mark of a reload) are not the application's: a delta that names one is refused, entry by entry. A key that moves between `persistent` and `persistent-secure` is removed from the scope it leaves, in the same delta, so no value stays in the clear where a secure one was.

**Reserved keys:** a key starting with `sec.` belongs to `persistent-secure` only. The browser clients keep the secure scope's values under that prefix, next to the plain ones, so a `session` or `persistent` key with it would be stored in clear among them: the server refuses to write one, leaves one out of a bootstrap, and a client refuses one in a delta (with a warning in its console).

**In non-browser clients:** the `session` scope is browser-specific; a desktop/mobile client typically handles only `persistent` (per-app local storage) and `persistent-secure` (the platform's secret vault) in the bootstrap/delta.

---

## 15. Refresh (F5) Flow and Reconnection

The goal is that, for the user, an F5 (or a reconnection) is imperceptible: same session, same state.

### 15.1 What the Client Preserves Locally

| Item | Where (browser) | Why |
|---|---|---|
| `appId` | browser session storage (key `app_id`) | Survives F5 → allows reusing the **same session** on the server. |
| reload mark | browser session storage (key `app_reloaded_for_session`) | Set while the page reloads for a refused session (4001): refused again before a handshake, the page is out of date. |
| session/persistent/secure storage | browser local storages | Reread by the client itself; resent encrypted to the server in the bootstrap. |

The first two keys are the bridge's own, kept outside any namespace. The session scope leaves them out of what it sends and does not write them when the host asks, whatever its namespace (an empty one included).

### 15.2 Sequence (Browser Mode)

1. The page reloads; the client is rebuilt.
2. **Retrieves `appId`:** the value in session storage. Since that storage survives F5, the **same `appId`** is reused. A tab with none (a new tab) obtains its own from the init endpoint (§5).
3. **Numbers its requests from `0`**, and says `"newPage": true` in its handshakes until one is answered: the host, which ran the requests of the page before under the same session, counts from the start again.
4. **Security:** the secure storage is decrypted again using the at-rest encryption key persisted locally (which survives F5).
5. **Reconnects the WebSocket** to `/dispatcher/{route}`; on open, does the handshake (§6) with its `appId` and the address it is at, then sends the bootstrap `storage`, ciphered with the new connection key, in its first message.
6. **Restores the route:** derives the `path` from the URL hash and submits `p.path` with event `-1`. The server responds with `uri`. The first address of the page and the answer to a Back or Forward take the place of the browser's entry (`replaceState`); a step of the user's makes one entry (`pushState`), which its later addresses replace; and the address the page is at already adds none. While a Back or Forward waits for its answer, an address in a message that answers an earlier request changes nothing.

### 15.3 Sequence (Server Side)

1. The server finds/creates the handler. The **application** (Presenters/Scopes) persists in the session registry as long as it has not expired.
2. If the session's application is still alive: it reattaches the new connection and **reinitializes the session for reconnection**:
   - forces resending the `uri` (clears the last sent fragment);
   - marks the history as dirty;
   - clears the `releasedViews` queue, and has the next write carry `activeViews` instead — the full list supersedes the releases, including any written to the dead connection;
   - marks **all** views as dirty, to be written **whole** → the next flush resends **every scope**, complete (§11.1).
3. **Old (superseded) connection:** the previous connection's `onClose` is ignored if it is no longer the active one, avoiding bringing down the freshly reconnected session.
4. **If the session expired** (removed by TTL without a connection, released when the connection dropped, or held by another instance): the application is **recreated**, after the handshake, from the bootstrap `storage` and the address in it (`p.path`, or the `event -1` of a new page), reconstituting the state; the message it was made from is answered with its `requestId` and its events are not run (§7.2). A page that is not new (`"newPage": false`) still holds the views of the session before: that answer carries, after the scopes, `activeViews` — the views of the session made again. Listed before the start, they would be the browser's alone (view ids repeat between sessions), and the client would let go of the views the session is about to send again. If the server is full → `4003 capacity_exceeded`; with a limit, the check and the making are one step, so sessions asked for at once never pass it.
5. **Dedup:** the per-session `lastRequestId` discards requests with an id `<=` the one already processed; a handshake with `"newPage": true` starts it again at `-1`, and one with `"newPage": false` keeps it, whatever its `requestId`, and its answer tells the page the last request run. Taking an id is one atomic step: the replaced connection, still delivering a request, and the new one, to which the client sent it again, cannot both carry it out. In a recreated session, it restarts at `-1`.

### 15.4 Reconnection Backoff (Client)

When the connection drops (error/close ≠ 4001):
- `delay = min(2000 * attemptNumber, 120000)` ms (2 s per attempt, capped at 120 s).
- The attempt shows on the client's own copy of the browser's scope, `error: {"numAttempt", "delay"}` (the host never sends it). Like every scope it holds data only: the socket's event stays out, since a view may copy its scope (the Solid bridge reconciles a `structuredClone` of it).
- A 1 s timer runs a visible countdown; on reaching `0`, it tries to reconnect. A connection that opens stops the countdown and hides the attempt, but keeps the counter: only the host's first answer after the handshake resets it. A session the host cannot make closes right after the handshake (`1011`), so a counter reset earlier would retry it every 2 s.
- The user may force "try now" (immediate attempt).
- **While not connected, the page takes no event of its views** (ADR 0121): from the drop until a handshake is answered, a view's event makes no request, nothing waits for the connection, and the form fields set before the drop for an event that had not gone, or set meanwhile, are dropped, with the files they name, and a pick of files meanwhile keeps none and answers that none was chosen (`[]`), so no value from before the drop goes with an event after it; the bridge's `submit` and `submitSilent` say they did not go. What the user did then never runs later, against a screen they no longer see. The requests sent before the drop and not answered still go again after the handshake (§15.3), and the page's own requests (its start, the keep-alive) are not refused. A Back or Forward meanwhile is not sent either: the browser stays at the entry it went to, and the next address the host gives (the answer to the handshake on a started session brings it) takes that entry's place, so the page and the host agree again. A page that never connected yet is not down: its start waits for the first connection, and its address goes in its start's form data whatever the connection. The page shows the connection's state from `error`, which stays, with no time left, from the socket's opening until the handshake is answered; the bridge tells no view that its event was refused.

### 15.5 Anti-Loop Guard

On receiving close `4001 reload_required`, the client **removes** the persisted `appId` and reloads — so the next boot obtains/generates a new `appId` instead of reusing the invalid one, avoiding a reload loop. It notes in session storage that it reloaded for this reason; if the new page's session is refused with `4001` too, **before any handshake was answered**, it does not reload again — the page is out of date (§10.3) and the user is told so. A handshake answered clears the note.

### 15.6 Reconnection in Non-Browser Clients

A minimal client core may not implement automatic reconnection — in that case, it exposes a hook to clear the scope map and leaves the reconnection policy to each shell. A desktop/mobile shell that wants parity with the browser must: persist the `appId`, and on reconnecting redo `init → WS → handshake → bootstrap(storage) → event -1`. Alternatively, it rebuilds the session from scratch via a new init.

---

## 16. Keep-Alive, Timeouts, Capacity, and Intervals

| Parameter | Value | Side |
|---|---|---|
| Automatic WS pings | 15 s | server |
| Application keep-alive | 15 s (event `2` on the Browser View; 80 ms debounce), and at once when the page becomes visible again | client |
| Background flush (dirty views) | 50 ms | server |
| Expiration check | 30 s | server |
| Session TTL (default) | 3 min | server |
| Response timeout | 10 s | client |
| WS connection timeout | 10 s | client |
| "submitting" spinner | appears after 200 ms, disappears after ≤15 s; not for an event the scope declares silent, `silentEventOf(...)` (what a view measures), which the generated emitter sends with `submitSilent`, nor for the Browser View's; on too while a navigation is held for its pending loads (§9.3), whoever started it | client |
| Reconnection backoff | `min(2000·n, 120000)` ms | client |

**Configurable TTL (server):**
- TTL `= 0` → no session outlives its connection: each waits only the grace after a drop (30 s).
- TTL `> 0` → a signed-in user's session stays alive for N seconds after the drop, waiting for reconnection.
- default → 3 min.

**Capacity:**
- Configurable maximum number of sessions (`-1` = unlimited). On reaching the limit: the init endpoint responds HTTP `503 {"error":"capacity_exceeded"}`; the WebSocket closes with `4003`.
- **Per client address** (the address `TrustedProxies` resolves, as for the sign-in), so that one client cannot take every place: at most `sessionsPerAddress` live sessions (default 50, high enough for an office behind one NAT), the next one closed with `4003` for that address only; and at most `sessionInitsPerMinute` calls of the init endpoint (default 60), the next answered HTTP `429 {"error":"too_many_requests"}` with `Retry-After`. `0` turns a limit off.
- A socket that sends no handshake within 10 s is closed with `1008` (§7.2): an open socket holds nothing until it proves its session.

**Release on disconnection:** a session that is **not** authenticated, or any session when the TTL is `0`, waits **30 s** for its client once its socket closed (`GRACE_AFTER_DROP`): a network that drops for a moment costs the page neither its session nor, on a host with a limit, its place. The expiration check releases it then, if no socket took it meanwhile; one that signed in meanwhile gets its whole life. If authenticated and with a TTL, it stays cached waiting for reconnection until it expires without a connection. While a message runs — from its start to its answer — no handshake, session start or other message of the session comes between; only the flush passes, to show what the message's events change while they run. A navigation halfway is not shown: the flush waits for it to end.

---

## 17. Cross-Platform Portability Notes

This protocol was designed for multiple client platforms: **web browser, desktop, and mobile**. To reimplement it in any technology (client or server), respect the following:

**What is immutable (the wire contract):**
- `appId` formation and validation (§3).
- The handshake of protocol version 3 (§6.1), with the `appId`, and its refusal.
- Cryptographic primitives: ECDH P-256 with keys as Base64 X.509 SubjectPublicKeyInfo; HKDF-SHA256 with the `appId` as salt and `wdc-cube-remote/aes-256-gcm/v1` as info; AES-256-GCM, **128-bit tag**, a **random 12-byte IV per value**, written `Base64(IV ‖ ciphertext ‖ tag)`.
- WebSocket path `/dispatcher/{route}`, the route being `part1` of the `appId`, and (optional) `wdc` subprotocol.
- Message fields in both directions (§8, §9), including `"#"` in the scope and `"<vsid>:<eventCode>"` in `event`, parsed on the **last** `:`.
- Whole scopes and patches (§11.1): `"~": true` marks a patch, merged field by field, `null` removing the field.
- Reserved event codes (`-1`, `-2`, `1`, `2`) and close codes (`1008`, `1011`, `4001`, `4002`, `4003`, `4004`).
- Three storage scopes (`session`, `persistent`, `persistent-secure`), with in-transit encryption for **all** of them and `secure` as an at-rest hint.
- URL fragment signature (`sign`) — the client must **never** try to navigate to unsigned paths; it only echoes the `p.path` it received.

**What is free per platform:**
- Backing of the storage scopes: on desktop/mobile, `session` = memory; `persistent` = file/preferences; `persistent-secure` = the platform's secret vault (Keychain on macOS/iOS, KeyStore on Android, an equivalent secret store on desktop).
- Reconnection: implement backoff and `appId` reuse (parity with the browser) **or** recreate the session via a new init.
- Rendering: the view reads its scope (indexed by vsid) and emits events via `submit(vsid, eventCode, formData)`; the UI technology is irrelevant to the protocol.

**Platform requirements to observe:**
- **Browser:** native cryptography usually requires a secure context (HTTPS/localhost); over plain HTTP, an own implementation of the primitives is needed, with identical parameters. Route reflection uses the URL hash (`#`).
- **Desktop/mobile:** use the platform's secret vault for `persistent-secure`; persist `appId`/request counter for transparent reconnection.

**Known pitfalls:**
- Nothing but the handshake may go out before the handshake answer: not a keep-alive, not a request. On the first connection they wait for it; after a drop a view's events are refused instead (§15.4, ADR 0121).
- The first message on a connection is the handshake answer: one that is not (no `serverKey`, another `protocol`, no `requestId`) closes the connection, and the client connects again.
- The ECDH shared secret is the raw 32-byte x-coordinate (what Web Crypto's `deriveBits(…, 256)` and JCA's `KeyAgreement` give), not a hash of it.
- The HKDF salt is the full `appId`, both parts and the dot, as UTF-8.
- `event` parsing uses the **last** `:` (the vsid contains `:`).
- A scope without `"~"` is a **total replace** per vsid; with `"~": true`, a **merge** in which `null` removes the field. Applying a patch as a replace loses every field it does not carry.
- The client is subordinate: it never invents vsids, never navigates without `sign`, and only garbage-collects views the server no longer lists **and** that are not mounted.

---

## 18. Appendix — Literal Table of Constants

| Constant | Value |
|---|---|
| Browser View classId | `7b32e816a191` |
| Browser View vsid | `7b32e816a191:0` |
| vsid field in the scope | `#` |
| Patch mark in the scope | `"~": true` (absent: the scope is whole) |
| Pending loads | `"pending": true` while loads are on their way; `"pending": false` once they are all answered (§9.3) |
| Hold of a pending navigation (client) | at most 1000 ms |
| Route field in the formData | `p.path` |
| Method parameter prefix | `p.` |
| Init endpoint | `GET /api/session/init` → `{appId}`; `503` when full, `429` past an address's share |
| WebSocket endpoint | `ws(s)://host/dispatcher/{route}`, route = `part1` of the `appId` |
| WS subprotocol | `wdc` (optional) |
| Session id endpoint | `GET /api/session/init` → `{"appId": "..."}` |
| Keys persisted on the client (browser) | `app_id`, `app_reloaded_for_session` (in session storage; never in the session scope) |
| Storage scopes on the wire | `session`, `persistent`, `persistent-secure` |
| Storage namespace prefix | `~<shellId>:` (e.g. `~rr:`) |
| Storage key prefix reserved to `persistent-secure` | `sec.` |
| Reserved eventCodes | `-1` start, `-2` historyChanged, `1` alertOk, `2` keepAlive |
| Close codes | `1008 handshake_timeout`, `1011 session_not_made`, `4001 reload_required`, `4002 unsupported_protocol`, `4003 capacity_exceeded`, `4004 session_replaced` |
| Capacity response (init) | HTTP `503 {"error":"capacity_exceeded"}` |
| Protocol version | `3` (handshake field `protocol`) |
| Handshake | `{"requestId", "newPage", "protocol": 3, "appId", "clientKey", "path"}` → `{"requestId", "protocol": 3, "serverKey"}`; refusal `{"requestId", "error": "unsupported-protocol", "protocols": [3]}`; within 10 s of opening |
| File requests (host) | `"fileRequests": [{"request", "id", "limit", "head"?}]` (§9.4) |
| File answer (client, binary frame) | `[4-byte big-endian header length][JSON header][bytes]`; header `{"request", "last"}` or `{"request", "failed": "tooLarge"\|"unreadable"\|"gone"}`; pieces of 32 KiB |
| Files in one form value | at most 100 |
| Download value | `{"name", "type", "url": "download/<id>?exp=&sig=", "inline"?}`, url relative to `<ctx>/dispatcher/<route>/`; lives 3600 s; at most 100 per session |
| Browser alert | `alertMessage: {"id", "args"}` (`-1` unexpected error) |
| Key agreement | ECDH P-256, keys as Base64 X.509 SubjectPublicKeyInfo, ephemeral per connection |
| Key derivation | HKDF-SHA256, salt = UTF-8 `appId`, info = `wdc-cube-remote/aes-256-gcm/v1`, 32 bytes |
| Ciphered value | AES-256-GCM, 128-bit tag, random 12-byte IV per value, `Base64(IV ‖ ciphertext ‖ tag)` |
| `sign(purpose, text)` | `base62( first 16 bytes of HMAC-SHA256(signingKey, utf8(purpose + "\n" + text)) )`; purposes `session-id`, `address` and `download` |
| `appId` | `base62(32 rnd bytes) + "." + sign("session-id", part1)` |
| Signing key | ≥ 32 bytes, given by the application; the WDC Store derives it from `security.jwt.secret` |
| Automatic WS pings | 15 s |
| Client keep-alive | 15 s (80 ms debounce) |
| Background flush | 50 ms |
| Expiration check | 30 s |
| Default TTL | 3 min |
| Reconnection backoff | `min(2000·n, 120000)` ms |
| Response/connection timeout | 10 s |

---

*The reference implementations (host and client shells) live in this repository under the remote presentation modules. See also [cube-mvp-multiplatform-architecture.md](cube-mvp-multiplatform-architecture.md).*
