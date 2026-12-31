# Running several instances

One backend instance needs nothing in this document. It is for putting several behind one address — for capacity, or so that one can stop while the others serve — and says what they must share, what each keeps in its own memory, and how requests have to be routed so that each reaches the instance that holds what it needs.

The demo runs two instances behind nginx in the compose setup of [`br.com.wdc.store.docker`](../fontes/br.com.wdc.store/br.com.wdc.store.docker/README.md), whose `check.py` checks it from outside. What that setup does not exercise comes from reading what each part keeps and where.

## What every instance shares

- **The database.** All the data, and also what makes a user's session outlive one instance:
  - the sessions (`EN_USER_SESSION`): who, with which roles, the refresh token and when the access token expires;
  - the sign-in challenges in flight (`EN_AUTH_NONCE`): a challenge answered by one instance and the login sent to another find the same nonce, used up once;
  - the failed sign-ins per account (`EN_LOGIN_FAILURE`): attempts spread over the instances count as one.
- **The configuration**, in particular:
  - `[security] jwt.secret`: it signs the access tokens, makes the salts answered for unknown users, gives the key the instances of the mesh prove to each other, and the key that signs the remote view's session ids and addresses. Instances with different secrets reject each other's tokens and mesh connections. A single instance without one generates its own on the first start; with `[cluster] peers` and none, the backend does not start.
- **The deployed web clients** (`deployment/` in the work directory), the same version everywhere.

## What each instance keeps in its own memory

| What | Where | If a request reaches another instance | What to route by |
|---|---|---|---|
| A **remote view session**: the presenters and views of one browser tab | `RemoteApplicationRegistry` | The registry there makes a new, empty session under the same id: what was on the screen is gone. With the mesh, the instance the tab left releases its copy (unless a socket still holds it there); without it, the copy waits to expire | The session's route, the last segment of the WebSocket's path (`/dispatcher/<route>`) |
| The **files a remote view session offers** (a download's bytes) and the **reads of the client's files** it waits for | `RemoteDownloads` and `RemoteClientFiles`, in the session | A download's address is not found there (`404`): only the instance holding the session has the file. A read waits on the socket of its session, so it never crosses instances | The session's route in the address (`/dispatcher/<route>/download/<n>`), as the socket's |
| The **key that signs remote session ids** | `RemoteAppSecurity`, with a key derived from `[security] jwt.secret` | With the same secret, nothing: a page served by one instance and its socket on another accept the same id. With different secrets, the signature does not check there, the host closes the socket with `4001`, and the page reloads | With a shared secret, nothing. Otherwise the session id (`/api/session/init`) and its socket must reach the same instance |
| The **answers of the writes** of the API, kept for two minutes by their `X-Request-Id` | `IdempotentWrites` (in `ApiDispatcher`) | A write sent again — an HTTP client's own retry — is carried out again there: the purchase is recorded twice | The API client: its `Authorization` header |
| The **tasks** of the actions that report, asked with `Prefer: respond-async` and followed under `/api/tasks`, kept two minutes once done ([ADR 0116](adr/0116-a-long-action-reports-how-far-it-got-to-its-caller.md)) | `ApiTasks` (in `ApiDispatcher`) | Another instance does not know the task: `404`, and the client does not get the answer | The API client: its `Authorization` header |
| A **copy of a user session**, read once | `AccessContextCache` | It works: the instance reads the session from the database once, and holds it. A session renewed or ended on one instance is dropped by the others as soon as the **mesh** tells them; without the mesh, a copy already held stays valid until its access token expires (30 minutes) | — |
| **Limits per address**: sign-in actions (`/api/auth/*`) per address and minute; remote view sessions per address, live and made per minute (`/api/session/init`) | `AddressRateLimit`, `RemoteApplicationRegistry` | Each instance counts its own: the effective limit is the configured one times the number of instances. That is on purpose: it guards against load, and counting every request in the database would cost a write each; the proxy is the place for it (below). Guessing one account's password is slowed down per account, in the database, however many instances there are | — |
| A **remote view signed in** as a user | `StoreApplicationImpl` (its `Subject` and its API session, `UserSession`) | With the mesh, when the user's sessions are ended on any instance (the password, roles or login changed, or the user was deleted), every instance has its remote views of that user check their session (`SessionQuery`), and signs out the ones whose session ended ([ADR 0035](adr/0035-a-remote-view-follows-its-user.md), [ADR 0041](adr/0041-presenters-reach-the-server-through-actions.md)); when notices may have been missed, every remote view checks its session. Without the mesh, only the instance that made the change does | — |
| The **product images** already served | `ProductImageCache` (filled by `ProductRepositoryImpl`) | With the mesh, every instance drops an image when it changes. Without it, only the instance that saved it does; another can keep serving the old one | — |

## The mesh between instances

With `[cluster] peers` in `application.toml`, the instances keep a WebSocket open to each other (`ClusterMesh`, route `/cluster`) and tell each other what the table above says the others must know: a session renewed or ended, a user's sessions ended, a product image changed, a remote view session that moved. One list can serve every instance — each one finds itself in it (it must be able to reach its own address to recognize itself) and leaves that address alone:

```toml
[cluster]
peers = ["ws://store-a:8080", "ws://store-b:8080", "ws://store-c:8080"]
```

- **It needs `security.jwt.secret`**: the two ends of each connection prove to each other a key derived from it (HMAC-SHA256 over a challenge each one makes), and nothing is read or sent before that. Either end gives up on a connection where the proofs are not done within 10 s — a peer that went silent mid-handshake sends no close — and the side that connects tries again. The messages travel as they are, and carry session ids: between instances not on a private network, use `wss://` addresses. `/cluster` is for the instances only: the compose setup's nginx answers 404 for it.
- **What is missed is made up for.** A connection that drops is opened again (1 s, doubling up to 30 s), and what was published meanwhile waits for it (the last 1000 messages). Each time another instance connects — at its start, or after a drop — the instance it reaches drops every user session and product image it holds, which are read again from the database; remote view sessions are left to expire. A remote view session is announced when its client arrives — made, or attached again by a reconnection — so an instance holding an idle copy of it lets go of that copy; the check that it is idle and its release are one step with a socket attaching it, so a reconnection that comes at that moment never attaches to a session being torn down. A connection is taken as dropped when a send fails, or after about a minute without an answer to its pings (60 to 80 s).
- **Every instance lists every other one.** An instance only hears from the ones that list it, and one without `cluster.peers` has no `/cluster` route: the others keep trying to reach it.
- `/health/ready` says how many other instances are connected (`cluster.peers`) and how many connections from this one are ready (`cluster.links`), without failing on it: an instance serves on its own while its peers are away. The same numbers are in `/metrics`.

The decision, and what else was weighed, is in [ADR 0029](adr/0029-sessions-in-the-database-and-a-mesh-between-instances.md).

## Routing

Two rules cover the table:

1. **A browser tab's socket stays on one instance**, reconnections included: hashing on the session's route in the socket's path (the session id's part before the dot) does it. The page itself can come from any instance, when every instance has the same `[security] jwt.secret`, which the session ids' key derives from. (With a secret per instance, the page must land with its socket — a load balancer's own sticky cookie does that; hashing on the id does not, because the page is requested before the id exists.)
2. **An API client stays on one instance**, so that a write it sends again reaches the instance that kept its answer: route by its `Authorization` header. (Its sign-in does not need it: the challenges are in the database, and a client with no token yet has nothing to send again.)

Each instance answers `GET /health/ready` with 503 when its database does not answer: point the load balancer's health check there. nginx open source has no active checks and never calls it: it takes an instance out only after connection errors, or the statuses listed in `proxy_next_upstream`.

The compose setup in [`br.com.wdc.store.docker`](../fontes/br.com.wdc.store/br.com.wdc.store.docker/README.md) runs this: two instances on their mesh, PostgreSQL, Prometheus, and nginx in front with [`nginx.conf`](../fontes/br.com.wdc.store/br.com.wdc.store.docker/nginx.conf) — rule 1 by the session's route in the socket's path, rule 2 by the `Authorization` header, and the `/api/auth` limit per address.

When an instance stops, what it held in memory is gone: its remote view sessions (a tab starts over on another instance, and its user signs in again) and the answers of the writes it kept (a write sent again after that is carried out again). The users' sessions of the API are in the database and survive.

## What to change for a real deployment

- **TLS** in front, and `wss://` addresses for the mesh outside a private network.
- **Keep `/cluster` off the public proxy**, as the compose setup's `nginx.conf` does: the instances reach each other directly.
- **Limiting requests per address at the proxy**, where every instance's traffic passes, with nginx's `limit_req` as the compose setup's `nginx.conf` does. Each instance's own per-address limit sees only what reaches it, so with N instances an address gets up to N times the limit: set `[security] auth.requestsPerMinute` to `0` and let the proxy limit. The same holds for `[server] sessionInitsPerMinute`: a session init carries no route, so the proxy spreads them over the instances. List the proxy in `[server] trustedProxies`, by its address alone, so each backend sees the client's address the proxy tells in `X-Real-IP` ([ADR 0073](adr/0073-the-client-address-comes-from-a-trusted-proxy.md)).

See also: [security-architecture.md](security-architecture.md) (sessions, limits), [bridge-skeleton-protocol.md](bridge-skeleton-protocol.md) (the remote view's sessions), [data-layer.md](data-layer.md) (the actions and their transactions).
