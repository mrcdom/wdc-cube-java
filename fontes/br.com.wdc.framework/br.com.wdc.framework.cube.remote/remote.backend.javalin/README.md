# remote.backend.javalin

The remote host's HTTP and WebSocket routes for **Javalin 7.3**. The protocol itself is in [`remote.backend`](../remote.backend/README.md), with no transport: this module adapts each Javalin socket to a `WebSocketConnection` and hands it to the `RemoteDispatcher`.

## Main Classes

| Class | Responsibility |
|-------|----------------|
| `RemoteHostModule` | Registers the routes below in a Javalin config; `withAllowedOrigins(...)` and `withTlsRequired(...)` set what the upgrade takes; `contextPathsUnder(frontendDir, prefix)` lists the frontends it serves, the folders of `frontendDir` whose name starts with `prefix` |
| `DispatcherController` | WebSocket `ws://.../dispatcher/{route}` (and `/{ctx}/dispatcher/{route}`): wraps each socket in a `JavalinWebSocketConnection`, enables pings every 15 s, and passes connect, message and close to the `RemoteDispatcher` |
| `JavalinWebSocketConnection` | A Javalin socket as a `WebSocketConnection`: its session id, `sendText`, `close` (only while open), and the client's address (`X-Real-IP` from a socket of a trusted proxy, `TrustedProxies`; the socket's own otherwise) |
| `UpgradePolicy` | Checks a socket before the upgrade, refused with `403`: an `Origin` that is neither this host's nor an allowed one, and, with TLS required, one that did not come over HTTPS (its own, or a trusted proxy's `X-Forwarded-Proto`) |
| `SessionInitController` | `GET /api/session/init` (and `/{ctx}/api/session/init`): a new `{appId}` for each client (a browser tab with none, a desktop or mobile application); HTTP 503 when the server is at capacity, 429 with `Retry-After` to an address past its inits a minute |
| `DownloadController` | `GET /dispatcher/{route}/download/{n}?exp=…&sig=…`: the file a session's scope offered (`Download`), at the address signed for that session until it expires; anything else 404 |
| `IndexHtmlController` | `before` handler on `/{ctx}/index.html`: anti-cache headers |

## Conformance

`DispatcherControllerTest` runs the host fixtures (`../conformance/host`) over a real Javalin socket, with the conformance application of `remote.backend`'s test jar.

## Dependencies

- `framework-cube-remote-backend`
- `io.javalin:javalin` 7.3.0
- `org.apache.commons:commons-lang3`

## Build

```bash
cd fontes && mvn clean install -pl br.com.wdc.framework/br.com.wdc.framework.cube.remote/remote.backend.javalin -am
```
