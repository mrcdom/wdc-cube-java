# 0041. Presenters reach the server through actions

- **Date:** 2026-12-18
- **Status:** Accepted; supersedes [0006](0006-access-control-at-the-rest-boundary.md), [0010](0010-client-driven-remote-transactions.md), [0031](0031-remote-transaction-owned-by-user-and-client.md) and [0033](0033-one-remote-transaction-per-user-at-a-time.md); amends [0007](0007-resource-calls-named-by-http-verbs.md) (calls become actions), [0032](0032-a-call-is-carried-out-once.md) (the id names an action call) and [0035](0035-a-remote-view-follows-its-user.md) (a remote view follows its user through its session); its parts on `RUN`, the `remote` and the recording registry are superseded by [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) (an action declares its contract, and the application holds what runs it)

## Context

Presenters reached the data through resource calls (`ProductQuery`, `PurchaseCreate`...) that used the repositories directly. Where presenters run on the server (Vaadin, SWT, the remote views) the repositories are the jOOQ ones. Where they run in the browser (teavm.web), the repositories are HTTP proxies, so the repositories themselves had to be published as a REST API, and everything that follows from that had to be built:

- **A data policy per entity, decided per row** ([0006](0006-access-control-at-the-rest-boundary.md), `DataPolicy`): a repository answers any criteria, projection and relation, so its API has to be secured for every use anyone could make of it, not for the uses the application has.
- **Transactions driven by the client** ([0010](0010-client-driven-remote-transactions.md), [0031](0031-remote-transaction-owned-by-user-and-client.md), [0033](0033-one-remote-transaction-per-user-at-a-time.md)): a write that took several repository calls (a purchase and its items) needed a transaction held open across requests, with owners, lifetimes, reapers and per-user limits.

Both were hard to get right, and both exist only because a flexible, general API crossed the network. An application does not need that API. It needs the actions its screens take: show a product, record a purchase, sign in. An action knows its context, so its security is the rule of that use, and it runs in one request, so its transaction is a local one.

## Decision

**Each thing a presenter asks of the server is an action: a class of the API contract that runs in the same process when the server runs it, and over REST otherwise. The repositories and the services behind them are the server's own; nothing outside the server reaches them.**

### The contract

- **An action is a class** named by its subject and a verb (`ProductQuery`, `PurchaseCreate`, `SignIn`), in a package per subject of the API module (`br.com.wdc.store.api.product`). Its request is private fields with fluent `withXxx(...)` setters and `xxx()` readers. Its `run(session)` hands the action to its static `RUN`, an `AtomicReference<ApiRun<Action, Result>>`.
- **`RUN` starts as `remote`**: one straight-line call through `HttpCall` that says the method, the route, the path and query values, the body and its codec, the errors the action may answer, and the codec of the answer. No branch may change any of these; a variation is another action.
- **The server binds `RUN` to the implementation** (`ApiImpl<Action, Result>`) when it starts. A presenter that runs on the server calls the same `run(session)` and never leaves the process.
- **The HTTP method says what the action guarantees**, as the verbs did ([0007](0007-resource-calls-named-by-http-verbs.md)). `GET` reads, with no transaction of its own. `POST`, `PUT`, `PATCH` and `DELETE` run inside one transaction of the module, opened by whoever runs the implementation, in the process or behind the dispatcher. A write sent again with the same `X-Request-Id` is carried out once ([0032](0032-a-call-is-carried-out-once.md)).
- **Codecs, not reflection, on the client.** Requests and answers are encoded with `JsonCodec`s written against `ExtensibleObjectOutput/Input`, so the contract compiles to the browser with TeaVM. Only the server reads the contract by reflection.
- **OpenAPI annotations document it.** `@Operation` goes on `run`, `@Schema` on fields and types. `docs/openapi.json` is generated from the contract.

### Errors

An expected failure is an item of an enum implementing `ApiError`. Each subject has its own enum (`PurchaseStructs.Error`), and the API has one for every subject (`Api.Error`: the session expired, forbidden, invalid input, not found, method not allowed, too many requests, unavailable, internal). An item has an HTTP status and a code made of the subject and its name (`purchase.INVALID_ITEM`). The server throws `ApiException(item, params)`. Over REST it travels as `{"code", "message", "params"}`, and the client throws it again only when the action declared that item: anything else is a mismatch between the two ends. Presenters show it by its code from the text catalog, which has a text for every item.

### The session

`run(session)` takes an `ApiSession`: anonymous, for the `@Public` actions, or the bearer of an access token. Every presentation holds the session it signs in to, whether its presenters run in the browser or on the server. When the access token is refused, the session renews it once with its refresh token and the call is made again. When the user's sessions were ended, the next action answers `SESSION_EXPIRED`, and the presentation signs out.

A user's sessions end when the user's login, password or roles change, or the user is deleted. The user repository ends them itself, once the change commits: no API writes users, and whatever writes one in the server goes through the repository. A remote view checks its session when it is told the user's sessions ended ([0035](0035-a-remote-view-follows-its-user.md)), instead of comparing what the user was when it signed in.

The sign-in actions (challenge, sign-in, resume, renew) are public and limited per client address and minute, over REST only: above the limit they answer `TOO_MANY_REQUESTS` with the `seconds` to wait, also sent as `Retry-After`. They write the session in transactions of their own (`ApiImpl.OwnTransactions`), not in the one the dispatcher would open, since a refused sign-in still records its failure.

### The server

- **One implementation per action**, without state. It gets the action and an `ApiContext`: the user, resolved from the token and `null` for a `@Public` action, the session, and the client's address. It decides who may do what, for this use, and reaches the repositories and services directly.
- **The registry** lists the implementations. At start, the server records every action's `remote` against a recording `HttpCall`, builds the route table from it, checks that each action has an implementation and each implementation an action, and binds `RUN`. A mismatch stops the start.
- **The dispatcher** is neutral: it takes a method, a path, the query, the headers and the body, and gives a status, headers and a body. The backend adapts it to Javalin under `/api`. It resolves the token, refuses an action that is not public without a session before reading what it asks, builds the action from the request, runs the implementation (in a transaction for a write), and turns an `ApiException` into its status and body. The database out of reach is `Api.Error.UNAVAILABLE` and an access the domain refuses is `Api.Error.FORBIDDEN`; any other exception is `Api.Error.INTERNAL`, with the detail only in the log.
- **Javalin is an adapter.** `JavalinApiRoutes` (in `framework.api.server`, with Javalin as an optional dependency) gives each action its route, adds the response headers ([0019](0019-api-response-headers.md)) and reads the whole body before answering. The OpenAPI document is written from the same recording (`OpenApiWriter`) and served next to the API.
- **Every host signs sessions.** The JWT secret is required wherever the actions run; there is no unsecured mode. The SWT desktop, a single-user host with no configuration of its own, makes a random secret at each start when none is configured.

### What goes away

- The REST API of the repositories (`persistence.rest`) and its HTTP client (`persistence.client`).
- The client-driven remote transactions: the `/api/tx` routes, `RestTransactionService`, `RemoteTransactionCoordinator` and its limits.
- The data policy (`framework.domain.security.policy`, the `XxxDataPolicy` classes): security belongs to each action.
- The resource call bases (`framework.domain.resource`): actions take their place.

## Consequences

- The surface exposed to the network is the list of actions the screens use, each with its own rule, and no longer every query a repository can answer.
- A write is one request and one local transaction. A purchase and its items are recorded by one action.
- Presenters depend on the API contract only. The domain, the repositories and the persistence are server-only modules, and teavm.web no longer compiles them.
- An action shaped for a screen returns what the screen shows, in one call. A new screen need usually means a new action, not a new query composed on the client.
- A program that wants to talk to the store uses the same contract, with the REST `HttpCall`.
- Server-hosted presenters now hold an API session (a row in `EN_USER_SESSION`) like any client, instead of proving the password and ending the session at once.

## Alternatives considered

- **Keep the repository API and secure it better.** The data policy already did, per role, row and field. The cost is in keeping it right for every combination of criteria, projections and relations, for uses no screen has.
- **One RPC route for every action** (`POST /api/<subject>/<action>`). Less to write per action, but the API stops being REST: no `GET`, no cache semantics, and a thinner OpenAPI. The straight-line `remote` costs a few lines per action and gives a real REST API.
- **Generate the route table at build time.** Recording at start is the same recording, always matches the running contract, and leaves no generated file to keep in step.
