# remote.bridge.java

Java bridge for the **Remote Cube MVP** Host/Shell protocol. Implements the client (shell) side of the protocol (version 3, specified in [`../conformance/README.md`](../conformance/README.md)) in plain Java — connects to `remote.host` over WebSocket, agrees on each connection's key with the host (ECDH P-256, HKDF-SHA256), navigates the presenter hierarchy, submits events and reads the received scopes (the view state each presenter publishes).

It is the Java counterpart of the React (`remote.bridge.react`) and TeaVM (`remote.bridge.teavm`) bridges — same protocol semantics, different technology.

## Responsibility

Provide the connectivity infrastructure for any Java client that needs to talk to a remote host without a graphical interface — used by `remote.shell.probe` (benchmarks/tests) and `remote.shell.swt` (SWT desktop shell).

## Main Classes

| Class | Responsibility |
|-------|----------------|
| `HostClient` | Entry point: one page of the remote protocol — `connect()` returns once the page's start is answered, `open()` at once; submits events (`submit()`, which answers `-1` while the connection is down: the event is refused, ADR 0121; `setFormField()`; a form field through `setScopeField()`, which keeps the value in the view's copy of the scope too), moves the history (`navigate()`), waits for answers (`awaitResponseFor()`, `awaitUntil()`) and reads the scopes |
| `HostClient.Options` | How a page starts: the address (`withPath`), what the tab and the client keep (`withSessionStorage`, `withPersistentStorage`), what a reload does, the reconnection's delays, the texts of the browser's alert |
| `HostClientSession` | The protocol's state, under one lock: the session id, the handshake of each socket, the queue of requests, the reconnection, the hold of a pending navigation, the storage |
| `Transport` | How the sockets open: the JDK's WebSocket, or the fake one of `ClientConformanceTest` |
| `SecretValue` | A form value ciphered as its request goes out, with the key of that socket (`HostClient.secret(text)`) |
| `MapClientStorage` | The storage a client keeps when it is given none: in memory, listing what it keeps, with a secure view of its own |
| `AbstractPresenterClient` | Base for presenter-typed clients — makes it easy to script flows (e.g. login, purchase) |

### The page

A page numbers its requests from `0`, and each waits in a queue until the host says it ran it: every message carries a `requestId`, and the requests not sent yet go together in one message. Each socket starts with the handshake — `{"requestId": <last answered, or -1>, "newPage": <true until a handshake was answered>, "path", "appId", "clientKey", "protocol": 3}` — and nothing else goes on it before the host answers. Right after the answer the first message goes, with what the page keeps (`storage`) and its language and time zone (`locale`: the JVM's default locale and zone, or what `Options.withLocale` reads; again in the next message after either changes): the requests from the first one the host did not run (the page's start, event `-1` of the browser, with its `p.path`), or the keep-alive (event `2` of the browser) when none waits. The keep-alive goes again every 15 s.

A socket that drops is one failed attempt, shown on the client's copy of the browser's scope (`error`: `numAttempt`, `delay`); the next socket opens after `min(2 s · n, 2 min)`, and the count starts again once the host answers past a handshake. Close codes:

| Code | What the client does |
|------|----------------------|
| 4001 | The session is not accepted: the tab forgets its id and the page reloads (by default, `HostClient` starts the page again, with a new id); refused again before any handshake was answered, the page stops |
| 4002 | The host does not speak protocol 3: the page stops |
| 4004 | Another connection took the session over: the page stops, and does not reconnect |
| 4003, 1011, any other | A reconnection, with the same id |

A page that stops (`isOutdated()`) sends nothing more and says why in the browser's `alertMessage` (`{"id": -1, "args": [text]}`); its OK (event `1` of the browser) reloads it. The browser's scope carries the host's alert in the same field: the same alert shown again arrives as the same value again.

What the client keeps goes to the host in the first message after each handshake, ciphered with that socket's key, by scope: `session` (the tab's storage, `clientSessionStore()`, which also keeps the session id apart), `persistent` (`clientPersistentStore()`) and `persistent-secure` (its `secure()` view). What the host changes in it comes in its answers and is kept by the client: a value is kept, `null` removes the key.

A navigation's message that says more is coming — `uri` with `"pending": true` — is held, together with every message after it, until one arrives without `"pending": true` or 1000 ms pass; then the held messages are applied in order, at once (scopes, `uri`, released views), and reach the waits (`awaitResponse`, `awaitResponseFor`, `awaitUntil`) together. A held answer is therefore at most a second late: the default waits (10 s) cover it. A message with `"pending": true` and no `uri` is applied at once. When the socket ends, what is held is applied.

### Conformance

`ClientConformanceTest` runs every client fixture of `../conformance/client` (`-Dconformance.client=<folder>` runs another copy) against `HostClient`, with a fake socket. The fixtures that check the browser's history (its entries, a Back of the user's) are skipped — `14-history.json`, `15-back-across-a-drop.json`, `19-progress-address.json`, `20-progress-address-across-a-drop-and-two-steps.json`, `26-history-replace.json`, `28-history-replace-up-to.json` — since a Java client has none: its address is the last `uri` the host sent, which `navigate()` moves as a Back does; so is `22-a-released-view-on-screen.json`, which needs a screen.

### Models

| Class | Responsibility |
|-------|----------------|
| `HostResponse` | Host response: `requestId`, `uri`, list of `ScopeSnapshot` |
| `ScopeSnapshot` | Scope of a view: `instanceId` + its `values` map |
| `ScopeMap` | Registry of the active scopes, by `instanceId` |
| `ChannelKey` | The connection's key: ciphers sensitive values for the host (`encipher`) and deciphers what it sends (`decipher`), with `ChannelCrypto` |

## Dependencies

- `br.com.wdc.framework.commons` — Base62, logging
- `com.google.code.gson` — parsing of the host's JSON response
- `org.slf4j:slf4j-api` — logging
- `org.apache.commons:commons-lang3`

## Build

```bash
cd fontes && mvn clean install -pl br.com.wdc.framework/br.com.wdc.framework.cube.remote/remote.bridge.java -am
```
