# Security Architecture

How WDC Store protects its data and its sessions, and why it is built this way: the trust boundaries of each kind of host, authentication, the authorization of each action, the security of the remote presentation channel, and the limitations an adopter has to weigh. It is written for software architects evaluating or extending the design; the hands-on guide for developers who use the framework is [Securing an Application with the WDC Framework](../fontes/br.com.wdc.framework/docs/security-guide.md).

## Table of Contents

- [Scope and Threat Model](#scope-and-threat-model)
- [Trust Boundaries per Host](#trust-boundaries-per-host)
- [Authentication](#authentication)
- [Authorization per Action](#authorization-per-action)
- [Authorization Where the Presenters Run on the Server](#authorization-where-the-presenters-run-on-the-server)
- [The Remote Presentation Channel](#the-remote-presentation-channel)
- [Known Limitations and Hardening](#known-limitations-and-hardening)
- [Decisions](#decisions)

---

## Scope and Threat Model

**What is protected:** the users' credentials and personal data, each customer's purchases, the catalog (against unauthorized changes), and the integrity of what is recorded — a customer must not set the price it pays, nor record a purchase in someone else's name.

**Who is considered:**

| Actor | Can do | Must not be able to |
|-------|--------|---------------------|
| Anonymous client | Reach the sign-in actions, the public product images and the static pages | Take any other action |
| Authenticated customer with a **modified client** | Send any request its token allows — any action, any values, any event payload | Read other users' data, act in another user's name, choose prices |
| Network observer | See the traffic | Read credentials or session data — assumes TLS in production |

Every client is assumed to be modifiable. In particular, the teavm.web frontend runs the presenters **in the browser**, so its code is no more trustworthy than a hand-written HTTP call.

Out of scope: denial of service, the hosting infrastructure, and the security of the database server itself.

---

## Trust Boundaries per Host

The same presenters run in five kinds of hosts, and the boundary between trusted and untrusted code is not in the same place in each:

```mermaid
graph LR
    subgraph Untrusted["Untrusted — runs on the user's device"]
        TW["teavm.web<br/><small>presenters in the browser</small>"]
        RS["Remote shells<br/><small>React, Flutter, TeaVM shell, CN1</small>"]
        HC["Any HTTP client"]
    end
    subgraph Trusted["Trusted — runs on the server"]
        REST["The actions under /api<br/><small>ApiDispatcher</small>"]
        HOST["Remote host<br/><small>presenters on the server</small>"]
        VA["Vaadin<br/><small>presenters on the server</small>"]
        IMPL["Action implementations<br/><small>authorization per action</small>"]
        REPO["Repositories"]
    end
    TW -->|"HTTP + JWT"| REST
    HC -->|"HTTP + JWT"| REST
    RS -->|"WebSocket: events, encrypted"| HOST
    REST --> IMPL
    HOST -->|"actions, in the process"| IMPL
    VA -->|"actions, in the process"| IMPL
    IMPL --> REPO
```

| Host | Where the presenters run | What crosses the boundary | Who authorizes |
|------|--------------------------|---------------------------|----------------|
| **teavm.web** | Browser | Actions: their request values | The **implementation of each action** |
| **Remote shells** (React, Flutter, TeaVM shell, Codename One) | Server | Events with their form data; scopes back | The presenter for what it shows and where it goes; the action's implementation for the data. The ids it receives in events are untrusted |
| **Vaadin** | Server | Vaadin's own component events | The same: the presenter, then the action |
| **SWT (local)** | Same process as the data | Nothing | The action, in the process (a single-user desktop application) |
| **External HTTP clients** | — | Actions: their request values | The implementation of each action |

Hence one authorization mechanism everywhere: **the action's implementation**, which the server runs the same way for a presenter in its process and for a call over REST ([ADR 0041](adr/0041-presenters-reach-the-server-through-actions.md)).

---

## Authentication

Sign-in and sessions are the framework's ([ADR 0105](adr/0105-sign-in-and-sessions-are-modules-of-the-framework.md)):

- `framework-auth` has the service, its stores and the implementations of the session actions;
- `framework-api` (`api.session`) has the actions and the client session, `UserSession`;
- `framework-cube-session` has the cycle of a session in the presentation.

The Store gives its users (`StoreAuthUsers`, over `EN_USER`) and its limits.

### Sign-in with SCRAM-SHA-256

The password never travels, and the database holds nothing that signs anyone in. The sign-in is **SCRAM-SHA-256** (RFC 5802 and 7677), the scheme PostgreSQL uses ([ADR 0024](adr/0024-scram-sign-in.md)):

```
1. POST /api/auth/challenge { userName }   → { nonce, salt, iterations, expiresAt }   nonce single-use, 60 s, for this user
2. digest         = MD5(password) as a signed integer in base 36          (PasswordUtil.hashPassword)
   SaltedPassword = PBKDF2-HMAC-SHA256(digest, salt, iterations)
   ClientKey      = HMAC(SaltedPassword, "Client Key")
   AuthMessage    = "n=<userName>,r=<nonce>"
   proof          = ClientKey XOR HMAC(SHA-256(ClientKey), AuthMessage)
3. POST /api/auth/login { userName, proof, nonce }
                                           → { user, accessToken, refreshToken, expiresAt, serverSignature, persistentToken }
4. the client checks serverSignature = HMAC(HMAC(SaltedPassword, "Server Key"), AuthMessage)
5. Authorization: Bearer <accessToken>     on every other action
```

`Scram` and `ScramVerifier` (`framework.api.security`, part of the actions' contract) compute both sides through the `CryptoProvider`, so the server, the presentation (`UserSession`) and the browser run the same code; they are tested against the RFC 7677 vector.

- **What the server stores** is a verifier, `SCRAM-SHA-256$<iterations>:<salt>$<StoredKey>:<ServerKey>` in `EN_USER.PASSWORD`, with a random 16-byte salt and 4096 iterations kept per verifier. `PasswordVerifiers` is the only place that makes one. A client works a proof only for a challenge within bounds — 4096 to 1,000,000 iterations, a salt of at least 16 bytes (`Scram.respond`): whoever answers in the server's place cannot ask for a proof cheap to attack offline, nor freeze the client with a huge count. The StoredKey checks a proof and the ServerKey signs the answer; neither signs anyone in, and guessing a password from them costs one PBKDF2 run per guess.
- **The server checks** that the proof, XORed with `HMAC(StoredKey, AuthMessage)`, hashes to the StoredKey, in constant time. The nonce is consumed on use (taken and read in one `DELETE … RETURNING`), expires in 60 seconds and is good only for the user it was made for, so a captured proof cannot be replayed.
- **The client checks** the server's signature before keeping the session: a server that does not hold the user's verifier cannot compute it.
- **An unknown user** gets a made-up salt, the same for the same name, and its proof is checked against a decoy verifier: the answers and the work do not tell whether a login exists. Every refusal is the same 401.
- **A stored MD5 digest** is the input of the key derivation, so the baseline migration (`Migration0001Baseline`, run by `DBCreate`) turns any digest left in `EN_USER.PASSWORD` into the verifier of the same password (H2 and PostgreSQL), without knowing any password.

**A login is unique whatever its case** and the spaces around it ([ADR 0034](adr/0034-a-login-is-unique-whatever-its-case.md)): `EN_USER.USERNAME_KEY` holds it trimmed and in lower case, under a unique constraint. A sign-in finds the user by it, and the made-up salt of an unknown user, the count of failed sign-ins and the challenges are all kept by it — every spelling of a login is answered alike, whether the user exists or not.

### Limits on guessing

| Limit | Where | Rule | Answer |
|-------|-------|------|--------|
| Failed sign-ins per account | `LoginThrottle`, in the database (`EN_LOGIN_FAILURE`) | 5 free failures in a row, then a wait of 30 s doubling up to 15 min; a success clears the count; failures older than 1 h are forgotten. Each attempt counts as a failure from the moment it is made, in one step with the check of the wait (a conditional `UPDATE`; an account with no failure kept, one `INSERT … ON CONFLICT DO NOTHING`), so attempts sent together are counted one after the other: past the free ones, one of them goes through, not all | 429 |
| Sign-in actions (`/api/auth/*`) per client address, over REST and from a remote view (its socket's address, the last one's after it closed) | `AddressRateLimit`, in each instance's memory | `[security] auth.requestsPerMinute` (default 60, `0` = none), fixed window per minute; the address behind a proxy listed in `[server] trustedProxies` is the one it tells in `X-Real-IP` ([ADR 0073](adr/0073-the-client-address-comes-from-a-trusted-proxy.md)) | 429 |

Both answer **429** `api.TOO_MANY_REQUESTS`, with the wait in `Retry-After` and in the body (`params.seconds`); the client throws the `ApiException` back, and the login screen says how long to wait. The per-account count holds whichever way the sign-in comes in — over REST or from a view whose presenters run on the server — and across instances, since it is in the database. It is a wait, not a lock: someone who knows a login can make its owner wait, never lock them out.

### Sessions and tokens

| Token | Form | Lifetime | Where it lives |
|-------|------|----------|----------------|
| Access token | JWT (HS256; claims `sid`, `sub`, `usr`, `exp`) | 30 minutes | Client memory / secure client storage |
| Refresh token | Random UUID, one per device | 7 days by default (`[security] refresh.token.ttl.days`), counted from the end of its access token; **rotated** on each refresh | The session, in the database (`EN_USER_SESSION`); secure client storage |
| Persistent token ("remember me", remote hosts) | Random 256-bit value; the server keeps only its SHA-256 digest (`EN_PERSISTENT_LOGIN`) | 30 days | The client's `persistent-secure` storage |

An access token names its session (`sid`) and is accepted only while **that session** is live (`AccessContextCache`); the session holds the user's id, login and role names. Sessions are kept in the database (`EN_USER_SESSION`), so any backend instance answers for a session made on another; each instance holds in memory the sessions it has read, and reads the database only for one it does not hold, or whose copy expired. A session renewed or ended on one instance is told to the others over their mesh ([running-several-instances.md](running-several-instances.md)), which drop their copy. The sign-in challenges in flight are in the database too (`EN_AUTH_NONCE`): a challenge from one instance is answered on another, and each nonce is used up once. Each device has its own session; logout removes the session of its refresh token — the database's word on whether that token is still the current one, not a copy an instance holds — and that device's access token stops working with it. A renewal carries the roles and login the user has **now**, read from `EN_USER`, and ends the session of a user who no longer exists; changing a user's roles, login or password, or deleting the user, ends every session of that user on every instance (`AuthenticationService.endSessionsOf`). Inside the transaction that makes the change, the sessions' rows are deleted only at its commit, and a request on any instance may read one meanwhile, or a sign-in read the user as it was: so once the change commits, the copies of those sessions are let go of again, everywhere, and the sessions of the user opened meanwhile end too. A sign-in reads the user again after making its session, and ends it if the user changed in between. Ending a session lets go of the copy both before and after its row is deleted, so a read in between does not hold it again. On the client, an access token refused with 401 is renewed once and the call repeated (`ApiSession.renew`, which gets the refused token; the `UserSession` the application holds): calls refused together renew the session once — the others find the new token — and a renewal never runs alongside a sign-in or a sign-out, so a late one cannot bring a signed-out session back. The renewed refresh token is kept where the sign-in keeps it, so a session restored after the app starts again uses the live one. **A remote view follows its user** ([ADR 0035](adr/0035-a-remote-view-follows-its-user.md), amended by [ADR 0041](adr/0041-presenters-reach-the-server-through-actions.md)). Its presenters run in the server and hold an API session like any client (`UserSession`, kept by `SessionApplication`): the sign-in opens one, and every action goes with it. The session ends with its application (`StoreApplication.release`: the page closed, or its remote session let go of), and the persistent sign-in stays, so the page that comes back starts a new one with it. A sign-in still on its way when the application ends is ended when it comes, with the persistent sign-in it made; an action that then finds the session ended does not sign the user out, so the persistent sign-in the client keeps stays. When a user's sessions are ended, the change, once committed, is told to every instance (`user-sessions-ended` over the mesh), and each remote view signed in as that user checks its session (`SessionQuery`): one whose session ended, or that answers another user, is signed out and shown the login, which says the session ended (the saved cart stays, for the same user to find). When notices may have been missed, every remote view checks its session. The persistent token has no session, so it does not open the API; it only starts a new session (`SessionResume`, `/api/auth/resume`), which an access token cannot do ([ADR 0054](adr/0054-the-persistent-sign-in-is-a-server-side-record.md)). It is a random value with nothing inside: the server keeps its digest with the user and the user's stamp, so a copy of the token reveals nothing, and a stolen database row cannot be turned into a token. A resume finds the row by the digest and is refused when the user's stamp is no longer the one recorded (a new password, roles or login) or the row expired, and the row is forgotten. Signing out removes the row of the token signed out with; ending a user's sessions removes all of that user's rows.

On the server side the requester is a `SecurityContext` — user id, user name, **role names** — that `ApiInvoker` resolves for each call and hands to the implementation in its `ApiContext`. The authentication contracts (`AuthenticationService`, `SecurityContext`) are in `framework-domain`; the implementation (`AuthenticationServiceImpl`) is the application's.

### Passwords

No action writes users, so no password travels to be stored. A verifier is made only by `PasswordVerifiers` (`fromPassword`), on the server, and the repository takes verifiers only: `UserRepositoryImpl` refuses any other value, so nothing but a verifier reaches the column, whoever writes it. A change of a user's login, password or roles, or the user's deletion, ends the user's sessions: `UserRepositoryImpl` calls `AuthenticationService.endSessionsOf` itself, once the change commits.

---

## Authorization per Action

### The design

The presenters reach the server only through actions (`br.com.wdc.store.api`, and the framework's session actions, `api.session`): a class per thing a screen asks — `ProductQuery`, `PurchaseCreate`, `ReceiptQuery`, `SignIn`. Each has one implementation on the server (`br.com.wdc.store.api.impl`, `XxxImpl`), which decides who may take it, for its one use, and reaches the repositories directly. The repositories have no API of their own: nothing outside the server sends them criteria or projections, so the surface exposed to the network is the list of actions the screens use, each with its own rule.

An action takes no criteria and no projection from the client: its request is the few values the screen has (a product id, the lines of a purchase, a page), and its implementation builds the query, with the projection of what the screen shows. A field the screen does not show is never read, so it cannot leak; a row the user may not see is not in the query.

### Who is asking

The access token travels as `Authorization: Bearer <token>` on every action over REST that is not public, and in the `ApiSession` the application's `LocalActionRunner` holds in the process. `ApiInvoker` (`framework.api.server`) runs every implementation, wherever its call comes from:

1. it resolves the token to its session's user (`AuthenticationService.resolveToken`), for each call — a token whose session ended resolves to none, and the database out of reach while it is resolved is `api.UNAVAILABLE` (503);
2. an action its contract does not mark public (`markPublic()`) is refused without a user: `api.SESSION_EXPIRED` (401), before its request is read. The public ones are the session actions that need no session (`SignInChallenge`, `SignIn`, `SessionResume`, `SessionRenew`, `SignOut`); the product images are a route of their own, outside the actions;
3. it hands the implementation the `ApiContext` (the user, the client's address, its language and time zone): nothing keeps the user in a thread. The language (`Accept-Language`, or a remote view's `locale`) and the time zone (`X-Time-Zone`) are the client's input, used only for what the user is shown — the language of a text, the day "today" is — never to decide what the user may do (ADR 0101);
4. it turns failures into the API's errors, each with the text of the error itself, never the domain's message: an `AccessDeniedException` into `api.FORBIDDEN` (403), a `NotFoundException` into `api.NOT_FOUND` (404), a `TooManyRequestsException` into `api.TOO_MANY_REQUESTS` (429, with the `seconds` to wait when it knows them); an `InvalidRequestException` into `api.INVALID_INPUT` (400), the one that keeps its detail, which tells the caller what to fix; the database out of reach (`DatabaseOutage`: an `OfflineException`, a JDBC connection failure, an SQL state of class `08` but `08P01`, or `57P01`–`57P03`, anywhere in the causes) into `api.UNAVAILABLE` (503); anything unexpected into `api.INTERNAL` (500), with the detail only in the server's log;
5. then it lets out only what the action may answer: an error its contract declares, or a common one any action may answer (`SESSION_EXPIRED`, `INVALID_INPUT`, `UNAVAILABLE`, `INTERNAL`). `api.FORBIDDEN`, `api.NOT_FOUND` and `api.TOO_MANY_REQUESTS` say something of the action itself and leave only an action that declares them (the price change declares `FORBIDDEN`, the sign-in actions `TOO_MANY_REQUESTS`); anything else is logged and answered `api.INTERNAL` (ADR 0061).

A write sent again with the same `X-Request-Id` is carried out once: its answer is kept for its user and the client that names itself (`X-Client-Id`), or, without a user, for that client and the SHA-256 of that very body — never for an address; a copy that comes while the first still runs waits, and past 30 s is answered `409 api.IN_PROGRESS`. A write that gives credentials (`SignIn`, `SessionResume`, `SessionRenew`, marked `keepNoAnswer()` in their contracts) keeps no answer: a copy, captured or not, is carried out again, and its own one-time checks refuse it (the nonce the first sign-in spent).

### The store's rules

| Action | Rule |
|--------|------|
| `ProductListQuery`, `ProductQuery`, `ProductPricesQuery` | Any signed-in user; a list is sliced within the row cap |
| `ProductPriceUpdate` | Only a user with one of its `ROLES` — ADMIN or MANAGER ([ADR 0050](adr/0050-an-action-for-some-roles-declares-and-checks-them.md)): checked first, so a customer learns nothing about the product (403 even for one that does not exist); a price is more than zero, at most one million dollars, in whole cents (`product.INVALID_PRICE`) |
| `ProductImageUpdate` | Only ADMIN or MANAGER (`ProductImageUpdate.ROLES`), checked first; the image is judged by its bytes, never by the name or type the client gave: a PNG or a JPEG by its first bytes, at most 2 MB (`product.INVALID_IMAGE`) |
| `PurchaseCreate` | Records a purchase **for the user of the session**: the request names no user. It carries product ids and quantities only — no date (the server's) and no price: each item costs what its product costs when it is recorded, read by the repository in the `INSERT` itself |
| `PurchasesPageQuery`, `ReceiptQuery` | Only the signed-in user's own purchases: a receipt is looked up by id **and** buyer, so another user's is "not found" (`purchase.NOT_FOUND`) |
| `SessionQuery` | The user of the session, as the database has it now |
| `SignInChallenge`, `SignIn`, `SessionResume`, `SessionRenew`, `SignOut` | Public; limited per client address over REST ([Limits on guessing](#limits-on-guessing)) |

What the data must be holds whoever writes: a line has at least one unit; a product's description keeps only lists, paragraphs, emphasis and http(s) links (`ProductDescriptions`, sanitized on write) — every client draws it as markup, so whatever would run in a buyer's browser is dropped before it is stored.

`Role` is only the list of roles — ADMIN, CUSTOMER, MANAGER —, parsed from the user's `roles` column and carried by the session; an action that is not for every signed-in user declares the roles that may run it (`ProductPriceUpdate.ROLES`) and checks them first in its implementation, `context.requireRole(ProductPriceUpdate.ROLES)`: 403 `api.FORBIDDEN` for a user holding none of them. The session tells the client the user's roles (`SessionUser.roles`), so a screen offers only what the user may do (`ProductScope.priceEditable`); the server checks again whatever the client sends.

**The JWT secret is required.** The backend does not start without `security.jwt.secret`, nor with a secret shorter than 32 bytes, or with an example's text, which is public (`JwtSecretRule`, which `AuthSettings` applies, refusing the framework's example; the Store's hosts add their own, `StoreConfig.PUBLIC_JWT_SECRET`), and it checks the secret before it opens the database: the tokens and the mesh's key derive from it. No committed configuration carries one. A secret configured — in `application.toml`, `application.local.toml`, or the container's environment (`STORE_JWT_SECRET`) — is the one used; with none, the backend generates a random one on its first start (48 bytes from `SecureRandom`, in Base64, `JwtSecretFile` of `framework-auth`), keeps it in `config/jwt.secret`, which git ignores and only its owner may read, logs a warning saying so, and reads it there on the next starts. The file is written to a temporary one, forced to disk and linked into place, so it appears whole and only once: two starts at once keep the one written first. Instances that accept each other's tokens need the same one: with `cluster.peers` and no secret configured, the backend does not start. The SWT desktop, a single-user host with no configuration of its own, makes a random one at each start when none is configured.

### What the actions refuse (tested)

| Request | Answer |
|---------|--------|
| An action that is not public, with no token or a token whose session ended | 401 `api.SESSION_EXPIRED` |
| A customer asks for another user's receipt | 404 `purchase.NOT_FOUND` |
| A customer changes a product's price (any product, even one that does not exist) | 403 `api.FORBIDDEN` |
| A customer replaces a product's image | 403 `api.FORBIDDEN` |
| An image that is not a PNG or a JPEG by its bytes, or larger than 2 MB | 400 `product.INVALID_IMAGE` |
| A price that is not more than zero, above one million dollars, or with a fraction of a cent | 400 `product.INVALID_PRICE` |
| A purchase with no lines, a line with no product, or a quantity under 1 | 400 `purchase.INVALID_ITEM` |
| Too many sign-in requests from one address | 429 `api.TOO_MANY_REQUESTS`, with `Retry-After` |

---

## Authorization Where the Presenters Run on the Server

In the remote, Vaadin and local hosts the presenter is server code, and it calls the same actions, in the process: the action's implementation decides on the data exactly as it does over REST. What the presenter adds is what it shows and where it goes, and two duties come with that:

1. **Ids that come from the client are untrusted.** A remote shell sends events with form data over the WebSocket, and a modified shell sends whatever it wants. The navigation the server builds from an event is signed by the server itself, so the signature does not vouch for the id inside it. The id goes to an action, which scopes it to the user: `ReceiptQueryImpl` looks up a purchase by id **and** buyer, so another user's receipt is "not found" (`StoreWorkflowTest.aReceiptOfAnotherUser_isNotFound`).
2. **The scope crosses the wire.** In the remote hosts, whatever the presenter puts in its scope reaches the client. It must not carry a field the screen does not show; a value the screen shows masked is masked by the presenter.

Navigation itself is protected: in the remote hosts and in Vaadin, the URL the client sends back is checked against the server's signature, and a tampered one is replaced by the current state ([protocol, §13](bridge-skeleton-protocol.md#13-navigation-and-url-signing)). In teavm.web, which signs on the client, the signature only guards against stale links; the actions' implementations are what protect the data.

---

## The Remote Presentation Channel

Between a remote shell and the host (full specification: [bridge-skeleton-protocol.md](bridge-skeleton-protocol.md)):

| Mechanism | What it gives |
|-----------|---------------|
| **Signed session id** (`appId`, §3) | HMAC-SHA256 with a key only the server has; a client cannot forge a session id, and a forged one closes the socket. The id goes in the handshake; the socket's path carries only its route, which opens nothing, so no proxy or access log records the id |
| **Checked upgrade** (§7.1) | Before the socket opens, the host refuses (`403`) an `Origin` that names neither its own host nor an allowed one — another site's page cannot open a session's socket in the user's browser — and, with `requireTls`, an upgrade that did not come over TLS |
| **Limits per client address** (§16) | At most 50 live sessions and 60 session inits a minute per address (configurable), and 10 s for a socket to send its handshake: one client cannot take every place of the host |
| **Handshake** (§6) | Each connection agrees on its own AES-256 key: ephemeral ECDH P-256, then HKDF-SHA256 salted with the session id. No long-lived ciphering key exists, so a recorded connection cannot be deciphered later. The exchange is not authenticated: it guards against a passive observer, and TLS against an active one (§6.5) |
| **Versioned protocol** (§6.1) | The handshake carries the protocol version; a client the host does not speak is refused with `unsupported-protocol` and told it is out of date, instead of failing in no clear way |
| **Encryption of sensitive values** (§6.3) | The client storage values and sensitive parameters (the typed password) are AES-256-GCM encrypted with the connection key, each with an IV of its own; the scopes and the events themselves are not — they rely on TLS |
| **Signed navigation** (§13) | A client cannot navigate to a place or parameters the server did not grant |
| **Files from the client** (§9.4) | What the client says of a file (name, size, type) is a claim: the presenter may refuse it before any byte goes, and asks for at most the bytes it takes; the host cuts a read past its limit. The bytes are judged by whoever uses them (the image by `ProductImageUpdateImpl`). They come only on the connection the handshake secured, and only for a read the host asked for |
| **Downloads** (§9.4) | An address is signed for its session (HMAC-SHA256, purpose `download`), lives an hour and is served only by that session: a stolen address is useless elsewhere and soon. The answer is an attachment (or inline), `nosniff`, with `Content-Security-Policy: sandbox; default-src 'none'` and no caching, so a file the user uploaded never runs as the site's page |
| **Client storage scopes** (§14) | `session`, `persistent`, `persistent-secure`; the secure one is also encrypted at rest (or kept in the platform's vault) |

The authentication token of a remote host — the persistent token — is kept in `persistent-secure` and used by `RootPresenter` to restore the session on the next visit.

---

## Known Limitations and Hardening

The reference implementation favors clarity over a hardened deployment. Before production, weigh these:

| Area | As implemented | Consequence | Hardening |
|------|----------------|-------------|-----------|
| Password storage | SCRAM-SHA-256 verifiers, 4096 PBKDF2 iterations | A database leak costs one PBKDF2 run per guessed password | More iterations as clients allow (each verifier keeps its count); a server-side pepper |
| Writes carried out once | The answers of writes, by `X-Request-Id`, for the user and the client (`X-Client-Id`), are kept in each instance's memory for two minutes; a write that gives credentials keeps none | A write sent again to another instance is carried out again | Route an API client to one instance (by its `Authorization` header — [running-several-instances.md](running-several-instances.md)) |
| Per-address limit | In each instance's memory: the sign-in limit, and the remote sessions and inits per address; the address is the connection's, or the one a trusted proxy (`[server] trustedProxies`) tells in `X-Real-IP` | With N instances, up to N times each limit; behind a proxy not listed, every client is the proxy | List the proxy in `trustedProxies`, or limit per address at the proxy |
| Persistent token revocation | A server-side record: removed at sign-out, and all of a user's when their sessions end | A copied token is valid until the device signs out, the user changes, or 30 days pass | Sign out on a device that may have been copied |
| Sessions | In the database, held in each instance's memory once read; a change told to the other instances over their mesh | Without the mesh (`cluster.peers`), a session ended on one instance stays valid on another that holds it, until its access token expires (30 min); the mesh's messages, session ids included, are not encrypted by it | Run the mesh between instances that share `security.jwt.secret`; `wss://` addresses outside a private network |
| Remote channel cryptography | Sensitive values are ciphered per connection (ECDH P-256, HKDF, AES-GCM); scopes and events are not encrypted by the protocol | Their confidentiality rests on TLS | Run only over HTTPS/WSS; keep `security.jwt.secret` secret, since the key that signs the remote session ids derives from it, and share it only among instances that must accept each other's sessions |
| Authorization per action | Each implementation states its own rule, in code | A new action is only as safe as the rule written for it | Review each new action's implementation: whose rows it reaches, which ids from the request it trusts |

---

## Decisions

| Topic | Decision |
|-------|----------|
| Where authorization lives | In the implementation of each action, the same for a presenter in the process and for a call over REST |
| What crosses the network | The actions the screens use, each with its request values; no criteria, no projections, no repository API |
| Session | Required for every action but the sign-in ones and the product image; refused before the request is read |
| Roles | ADMIN, CUSTOMER, MANAGER; a role carries no permissions — an action that needs one declares it and checks it (`context.requireRole`) |
| Expected failures | An item of an `ApiError` enum, with its status and code (`purchase.INVALID_ITEM`); anything else is `api.INTERNAL`, detail only in the log |
| Purchases | Recorded for the user of the session; read only by their buyer |
| Price of an item | Decided by the server, from the product, in the `INSERT` |
| JWT secret | Required wherever the actions run; no unsecured mode |
| Where sign-in lives | In the framework (`framework-auth`, `api.session`, `framework-cube-session`); the application gives its users (`AuthUsers`), its table names and its limits |
