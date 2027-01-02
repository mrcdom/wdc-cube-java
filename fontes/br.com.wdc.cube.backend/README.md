# WeDoCode Cube Backend

Standalone HTTP server built with [Javalin 7.3.0](https://javalin.io). It is the composition root of the WDC Store: it wires the database, the repositories and the transactions, and serves the web frontends, the remote host (WebSocket) and the REST API from a single self-contained JAR.

## Overview

The server:
- Serves each web frontend found under the work directory's `deployment/<name>` at its own context (`/<name>/...`), with a landing page at `/` listing them
- Redirects in-context paths that are not static files to the context's `index.html` (SPA routing)
- Hosts the application sessions of the remote frontends (React, Flutter) through `remote.host`
- Publishes the store's actions under `/api` (`/api/auth/*`, `/api/products/*`, `/api/purchases/*`, `/api/session`), at the root and under each frontend context, with their OpenAPI document next to them
- Wires the persistence and the actions (`BusinessContext`): DataSource (Agroal), JTA (Narayana) when configured, repositories, transactions, schema creation, and `StoreApiImpls.start(...)`, which binds each action to its implementation for the presenters that run here

## Building

Build from `fontes/` (Java 25):

```bash
cd fontes && mvn clean package -DskipTests
```

The fat JAR is created at:
```
fontes/br.com.wdc.cube.backend/target/br.com.wdc.cube.backend-1.0.0.jar
```

## Running

The usual way is `./work/bin/start-server.sh [port]`, which passes the repository's `work/` as the work directory and builds the JAR if it is missing.

The server does not start without a **work directory**, given by `--workdir=<folder>` or the `STORE_WORKDIR` variable; the folder must exist. Everything comes from its fixed subfolders: `config/` (`application.toml`, `application.local.toml`, `logback.xml`), `data/`, `log/`, `tmp/` and `deployment/`. A second backend with another configuration is just another folder.

The port is resolved in this order, each one overriding the previous:

1. `server.port` in `application.toml` (default 8080)
2. the first command-line argument other than `--workdir=`
3. the `SERVER_PORT` environment variable

```bash
java -jar fontes/br.com.wdc.cube.backend/target/br.com.wdc.cube.backend-1.0.0.jar --workdir=work 9090
# or: STORE_WORKDIR=work java -jar ... 9090
```

From Maven: `cd fontes/br.com.wdc.cube.backend && mvn exec:java` (the repository's `work/`; `-Dworkdir=<folder>` for another).

## URLs

After starting the server:

- **Landing page**: http://localhost:8080/ — links to each frontend context
- **Health**: http://localhost:8080/health/live (the process answers; `/health` is the same) and http://localhost:8080/health/ready (the database answers too; 503 when it does not)
- **Metrics**: http://localhost:8080/metrics — Prometheus format, only when `[management] token` is set, with `Authorization: Bearer <token>` (see [Observability](#observability))
- **Sign-in**: http://localhost:8080/api/auth/challenge (POST `{userName}`), then http://localhost:8080/api/auth/login (POST)
- **The actions**: http://localhost:8080/api/* (Bearer JWT required, but for the sign-in actions and the product images) — the list is [docs/openapi.json](../../docs/openapi.json)
- **OpenAPI**: http://localhost:8080/openapi.json
- **Product Images**: http://localhost:8080/image/product/{productId}.png (public, no auth; also under a frontend's context, `/<context>/image/product/{productId}.png`) — see [Product images](#product-images)

## Features

### Static Asset Serving
Each subdirectory of the work directory's `deployment/` (filled by `./work/bin/build-frontends.sh`) is registered as an external static file source at `/<subdir>`, together with the actions under `/<subdir>/api/...`. Images packaged in the classpath (`/META-INF/resources/images`) are served at `/images`.

### Product images
`ImageController` serves `GET /image/product/{productId}.png`, for a page's `<img>`: the PNG, with `Cache-Control: no-cache` and an `ETag` (the first 16 bytes of the image's SHA-256, quoted). The address stays when the image changes; the browser keeps the image and asks again on every use, and an `If-None-Match` naming the current `ETag` gets `304` without the image. `?size=` scales it to that many pixels on its longer side, keeping the proportion (16 to 1024: a number outside is brought to the nearest end; an image already that small is served as it is). The image comes from `ProductRepository.fetchImage(productId, size)`, original or scaled, whose cache (`ProductImageCache`) keeps both and drops them once the image changes, here or on another instance, so the `ETag` follows the image either way. `204` when the product has no image, `404` when there is no such product, `400` when the address names no product number or the size is not a number.

### SPA Routing
A before-handler redirects a request at `/<context>/...` to `/<context>/index.html` when its path is not a file the context holds, does not contain `/api/` or `/dispatcher/` and does not start with `/ws/`, `/health`, `/dispatcher`, `/web-cache/` or `/__dev/`. A deployed file is served whatever its extension (`application/octet-stream` when its type is not known), but a hidden one (a name that starts with a dot) goes to the page. A missing file with an extension a page's bundle has (`.js`, `.css`, `.png`...) is a 404 ([ADR 0172](../../docs/adr/0172-a-deployed-file-is-served-whatever-its-extension.md)).

### Sessions
The application sessions of the remote frontends are managed by `remote.host`. Their limits come from the `[server]` section of `application.toml`: `maxSessions` (concurrent sessions), `sessionTtlSeconds` (how long an authenticated session survives a WebSocket disconnect), `sessionsPerAddress` and `sessionInitsPerMinute` (one client address's share: 50 live sessions and 60 inits a minute by default, `0` for none), and `requireTls` (refuse a socket upgrade that did not come over TLS; off by default, on in production). An upgrade whose `Origin` names neither the page's own host nor one the CORS settings allow is refused. Any other session, or every one when `sessionTtlSeconds = 0`, waits 30 s for its client after a disconnect.

### Several instances

With `[cluster] peers`, the instances keep a WebSocket mesh between them (package `cluster`: `ClusterMesh` at `/cluster`, `StoreCluster` for what goes on it) and tell each other the user sessions renewed or ended, the product images changed, and the remote view sessions that moved. One list can serve every instance; each finds itself in it. It needs `[security] jwt.secret`, from which the key they prove to each other is derived:

```toml
[cluster]
peers = ["ws://store-a:8080", "ws://store-b:8080"]
```

What the instances share, what each keeps in memory and how to route them: [running-several-instances.md](../../docs/running-several-instances.md); a compose setup with two instances: [br.com.wdc.store.docker](../br.com.wdc.store/br.com.wdc.store.docker/README.md).

### CORS
Configured in `[server]`: `cors.allowAll` lets any origin read the answers (`*`, development), without credentials — the two together stop the start; otherwise only the origins in `cors.allowedHosts` get the CORS headers (the framework's `Cors`, `framework.api.server.javalin`; [ADR 0166](../../docs/adr/0166-cors-is-the-frameworks-and-an-origin-is-compared-by-its-parts.md)) — `scheme://host[:port]` as the browser sends it, compared by its parts (`https://x:443` is `https://x`), a host without a scheme meaning https, `*.example.org` for its subdomains. A request from another origin is served without them, not refused: the browser keeps the response from that page. `cors.allowCredentials` defaults to `true` (`false` with `allowAll`). The answers expose `Server-Timing` to the pages allowed, and, unless the policy is `*`, every answer carries `Vary: Origin` (a `Vary` added later goes after it, `Cors.addVary`). A request whose `Origin` names the host and port it was sent to is the server's own and needs no entry (judged by its `Host`): a page served here loads its scripts and calls the API at whatever address the server is reached, behind a proxy included.

### Development mode
With `server.devMode = true`, the server registers the development endpoints: live reload (`/__dev/ws`, `/__dev/notify`), database reset, heap and GC. It is off unless set: the versioned `work/config/application.toml` turns no development setting on; turn it on in `work/config/application.local.toml`, which git ignores.

### Web cache
`/web-cache/<host>/<path>` serves the scripts, styles and fonts the pages load from a CDN, kept under `data/web-cache` after the first fetch. It fetches only from `[server] webCache.hosts` (by default `cdn.jsdelivr.net`, `fonts.googleapis.com`, `fonts.gstatic.com` and `jspm.dev`); any other host, and a path with a `.` or `..` segment, is `404`, and a redirect is followed only to a listed host, over https, at most 5 times.

### Logging
SLF4J + Logback. `LogBootstrap` loads the work directory's `config/logback.xml`, which writes to its `log/` (the repository's `work/` has one); without it, a built-in configuration logs to the console only, at the same levels, and nothing is written to the work directory. The first line of the log says which (`Logging configured from …`). A start that fails prints why and ends the process with 1; a work directory that is missing ends it with 2.

### Observability

`Observability` (package `observability`) keeps a Micrometer `PrometheusMeterRegistry`, added to Micrometer's global registry, and serves it at `GET /metrics` when `[management] token` is set (401 without the right `Authorization: Bearer`, no route without the setting). What it records:

| Meter | What |
|-------|------|
| `jvm_*`, `process_*`, `system_*` | memory, GC, threads, classes, CPU, uptime |
| `http_server_requests_seconds{method,route,status}` | every HTTP request, labeled by the route **as declared** (`/api/products/{productId}`); requests that match no route (static files, redirects, 404s) share `unmatched` |
| `store_signins_total{outcome}` | sign-ins: `ok`; `refused` (wrong password, unknown user, bad nonce); `throttled` (refused while the account must wait) |
| `store_sessions_live`, `store_sessions_renewed_total`, `store_sessions_changed_elsewhere_total` | user sessions held in memory; sessions renewed by refresh token; copies dropped because another instance renewed or ended them |
| `store_cluster_peers`, `store_cluster_links_ready`, `store_cluster_messages_{sent,received}_total{type}`, `store_cluster_connections_total` | with `[cluster] peers`: other instances connected here; connections from here, ready; the mesh's messages; connections made |
| `store_remote_sessions`, `store_remote_messages_seconds{outcome}` | remote view sessions alive; each client message the host handled, `ok` or `failed` |

The framework modules take no metrics library: the backend reads what they expose (`RemoteApplicationRegistry.onMessage`), and `persistence.impl` counts the sign-ins in the global registry. The health checks are open: `/health/live` and `/health/ready`; with the mesh, `/health/ready` also says how many other instances are connected (`cluster.peers`, `cluster.links`), without failing on it.

## Technical Details

- **Framework**: Javalin 7.3.0
- **Java Version**: 25
- **Assembly Method**: maven-shade-plugin with manifest configuration
- **Entry Point**: `br.com.wdc.cube.backend.BackendServer`

## Dependencies

Core dependencies:
- `remote.host` - Remote host (WebSocket), views of the remote frontends
- `br.com.wdc.store.api.impl` - The actions' implementations (and, through it, the contract, the domain and `framework-api-server`)
- `br.com.wdc.store.scripts` - Schema and seed (`DBCreate`, `DBReset`)
- Javalin 7.3.0 - Web framework
- Agroal + Narayana - Connection pool and JTA transaction manager (in `supports/`)
- H2 and PostgreSQL - JDBC drivers
- Logback - Logging
- Micrometer (Prometheus registry) - Metrics at `/metrics`

Versions are managed by the `framework-dependencies` BOM.

## Deployment

The fat JAR runs on any environment with Java 25+. Give it a work directory that holds `config/application.toml`:

```bash
# Copy JAR to server
scp br.com.wdc.cube.backend-1.0.0.jar user@server:/opt/app/

# Run with systemd (example)
[Service]
ExecStart=/usr/bin/java -jar /opt/app/br.com.wdc.cube.backend-1.0.0.jar
Environment="STORE_WORKDIR=/var/lib/wdc-store"
Environment="SERVER_PORT=8080"
```

## Security

`[security] jwt.secret` signs the sessions, and every action but the public ones needs a session. A configured one is the one used, and a weak one stops the start, before the database opens (`JwtSecretRule`, which `AuthSettings` applies, with the Store's own example, `StoreConfig.PUBLIC_JWT_SECRET`); with none, the backend generates a random one on its first start (`JwtSecretFile` of `framework-auth`: 48 bytes from `SecureRandom`, in Base64), keeps it in `config/jwt.secret`, which git ignores and only its owner may read, logs a warning saying so, and reads it there on the next starts. The file appears whole and only once: two starts at once keep the one written first. With `[cluster] peers` none is generated: the instances of a mesh all need the same one, and the backend does not start without it.

### Authentication Flow

The sign-in is SCRAM-SHA-256 ([security-architecture.md](../../docs/security-architecture.md#sign-in-with-scram-sha-256)):

1. Client sends `POST /api/auth/challenge` with `{userName}` and gets a single-use nonce, the salt and the iterations of the user's verifier
2. Client derives the key (`Scram`: PBKDF2-HMAC-SHA256 over the password's MD5 digest) and computes its proof
3. Client sends `POST /api/auth/login` with `{userName, proof, nonce}`
4. Server checks the proof against the stored verifier and returns `{user, accessToken, refreshToken, expiresAt, serverSignature, persistentToken}`; the client checks the server's signature
5. Every other action must carry `Authorization: Bearer <accessToken>`

Five failed sign-ins in a row make the account wait (30 s, doubling up to 15 min), counted in `EN_LOGIN_FAILURE`; the sign-in actions take at most `[security] auth.requestsPerMinute` requests (default 60) per client address, over REST and from a remote view. Behind a proxy, list its address in `[server] trustedProxies` (addresses and CIDR ranges): only from it is `X-Real-IP` believed, on the REST and the remote views' sockets alike. Both answer 429 `api.TOO_MANY_REQUESTS` with `Retry-After`.

### Who may take each action

`ApiDispatcher` (`framework.api.server`, adapted to Javalin by `JavalinApiRoutes`) answers every request under `/api`:
- Reads the Bearer token; an action that is not public is refused without one — 401 `api.SESSION_EXPIRED` — before its request is read
- `ApiInvoker` resolves the token to its session's user, hands that user to the implementation in its `ApiContext` (`context.user()`), and opens the transaction of a write
- Each implementation (`store.api.impl`) decides who may take it ([security-architecture.md](../../docs/security-architecture.md#authorization-per-action)); an `AccessDeniedException` becomes 403 `api.FORBIDDEN`, the database out of reach 503 `api.UNAVAILABLE`

### Startup Order

`BackendServer.start()` calls `BusinessContext.configure()` **before** `createJavalinApp()`, so the actions are registered (`StoreApiImpls.start`) when `configureApi` publishes them. `BusinessContext.start()` runs after the app is created, and the server starts listening last; then the mesh, if any, connects to its peers, so that each instance can reach its own address in the list.
