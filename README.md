# WDC Cube Java v2

An architectural proposal for building applications with the **Cube MVP** pattern — a variation of Model-View-Presenter with hierarchical presenters, intent-based navigation and serializable scopes (the view state each presenter publishes).

This project serves as an **architectural reference** for new projects, demonstrating the complete implementation of an e-commerce system (WDC Store) with a Java backend and **five independent frontend implementations** — React (web/remote), Flutter (mobile/desktop/remote web), Vaadin (web/server-side), SWT (native desktop) and TeaVM (web/desktop/Android/iOS via Tauri) — proving that the view layer is fully decoupled from the presentation logic.

## Where to start

| You want to… | Read |
|---|---|
| Grasp the idea in a few minutes | [The Cube MVP pattern](#cube-mvp-pattern) and the [architecture overview](#architecture-overview), just below |
| See it run | [Build](#build) and [Running](#running), or the [Store's four commands](fontes/br.com.wdc.store/README.md#run-it-in-4-commands) |
| Build your own application on the framework | The [guides](fontes/br.com.wdc.framework/docs/README.md), starting with [your first screen, end to end](fontes/br.com.wdc.framework/docs/tutorial.md); the [glossary](fontes/br.com.wdc.framework/docs/glossary.md) names every concept |
| Understand the architecture as a whole | [Cube MVP — Multiplatform Presentation Architecture](docs/cube-mvp-multiplatform-architecture.md), [the data layer](docs/data-layer.md), [the security architecture](docs/security-architecture.md) |
| Look up the wire or the operations | [The remote protocol](docs/bridge-skeleton-protocol.md), [the REST API's contract](docs/openapi.json), [running several instances](docs/running-several-instances.md), [throughput and memory](docs/throughput-and-memory-analysis.md) |
| Know why the code is the way it is | The [architecture decision records](docs/adr/README.md) |

## Cube MVP Pattern

Five ideas carry the whole pattern:

1. **A presenter publishes a scope.** The scope is the state of one piece of screen: observed fields (`Prop`) and the events the view may fire. The presenter fills it and never sees a view.
2. **A view only reads the scope and fires its events.** It never calls the presenter, and nothing it does returns a value. Any technology that can draw a scope can be plugged in: the same presenters run under React, Flutter, Vaadin, SWT and TeaVM.
3. **Presenters form a tree of places.** Each place is a destination (`product`, `cart`), declared by a keys class that is the only one to know its parameters. A parent shows its child's scope in a slot.
4. **Navigation goes by intents.** An intent names the target place and its parameters, and its text form is the address in the browser (`product?pr-id=42`). Every presenter on the path reads its part, so an address rebuilds the screen after F5 or a shared link.
5. **Presenters reach the server only through actions.** An action is one request a screen makes. It runs in the server's process or over REST, with the same rules either way.

```mermaid
graph TD
    Root["RootPresenter"]
    Root --> Open["OpenPresenter (guard: signed out)"]
    Root --> Restricted["RestrictedPresenter (guard: signed in)"]
    Open --> Login["LoginPresenter"]
    Restricted --> Home["HomePresenter"]
    Home --> ProductsPanel["ProductsPanelScope (segment)"]
    Home --> PurchasesPanel["PurchasesPanelScope (segment)"]
    Home --> Product["ProductPresenter"]
    Home --> Cart["CartPresenter"]
    Home --> Receipt["ReceiptPresenter"]
```

In the remote frontends, each scope goes to the client over a WebSocket, first whole and then as patches of what changed, and the client sends the events back. The [tutorial](fontes/br.com.wdc.framework/docs/tutorial.md) walks through one screen of the Store piece by piece, and the [glossary](fontes/br.com.wdc.framework/docs/glossary.md) says what each name means.

## Architecture Overview

The presentation (presenters, scopes, navigation) is plain Java, and it runs where the application needs it: in the server's process, with views that draw remotely or in the same process, or on the client, reaching the server through the actions.

```mermaid
graph LR
    subgraph Client["Client process (browser, device)"]
        RV["Remote view<br/><small>any UI that speaks the scope protocol:<br/>a web SPA, a mobile or desktop app</small>"]
        CP["Presentation on the client<br/><small>the same presenters, compiled for it,<br/>and a view of its own</small>"]
    end

    subgraph Java["Java process (server or desktop)"]
        LV["Local view<br/><small>a server-side web UI<br/>or a desktop toolkit</small>"]
        P["Presentation<br/><small>presenters · scopes · navigation</small>"]
        A["Actions<br/><small>contract · authorization per action</small>"]
        D["Domain + persistence<br/><small>repositories · criteria · transactions</small>"]
        DB[("Relational database")]
    end

    RV <-->|"scopes and events<br/>(WebSocket)"| P
    LV <-->|"in memory"| P
    P -->|"in the process"| A
    CP -->|"REST"| A
    A --> D --> DB
```

The views never reach the server themselves: they read a scope and fire its events. Whichever box they sit in, the presenters run the same actions, and each action's implementation decides who may do it.

The Store shows each shape with technologies of its own:

| Shape | The Store's frontend | Transport | Module |
|-------|----------------------|-----------|--------|
| Remote view | React 19 + TypeScript + Spectrum Web Components (web SPA) | WebSocket (JSON delta) | `view.remote` |
| Remote view | Flutter 3 + Material (mobile, desktop, web) | WebSocket (JSON delta) | `view.remote` |
| Local view, server-side web | Vaadin 25 + Lumo | Server Push (Atmosphere) | `view.vaadin` |
| Local view, desktop | Eclipse SWT 3.136.0 | Direct, in memory | `view.swt` |
| Presentation on the client | TeaVM 0.17 + Tauri 2 + Spectrum Web Components (web, desktop, Android, iOS) | REST (the actions, `HttpActionRunner`) | `view.teavm` |

**Key features:**

- **View independence** — the same presenters and scopes feed every view; the Store draws them with five technologies (table above)
- **No DI frameworks** — injection via `AtomicReference<T> BEAN` (static service locator); services receive their dependencies in the constructor
- **Virtual Threads** (Java 21+) — WebSocket connections with minimal memory consumption
- **RBAC security** — SCRAM-SHA-256 sign-in with JWT, failed sign-ins slowed down per account, roles (ADMIN, CUSTOMER, MANAGER) checked by each action's implementation, wherever its presenter runs
- **Remote channel security** — each connection agrees on its own key (ECDH P-256 + HKDF-SHA256); sensitive values travel AES-256-GCM encrypted with an IV of their own; session ids and addresses are signed with HMAC-SHA256; the host refuses an origin it does not know, limits the sessions and inits per client address, and can require TLS ([ADR 0118](docs/adr/0118-a-socket-proves-its-session-in-the-handshake-and-the-host-guards-the-upgrade.md))
- **Real-time communication** — bidirectional WebSocket with automatic keep-alive
- **External configuration** — TOML for every implementation

## Module Structure

```mermaid
graph TD
    fontes["fontes/"]

    subgraph Framework["br.com.wdc.framework"]
        commons["commons<br/><small>Utilities, serialization, crypto, log, scheduler</small>"]
        data["domain · persistence · jooq · migration<br/><small>Repositories, criteria, transactions, queries, schema</small>"]
        apiFw["api · api.processor · api.server · auth<br/><small>The actions, their codecs, their server side, sign-in</small>"]
        cube["cube · cube.session · cube.test<br/><small>Cube MVP: presenters, scopes, navigation; sessions; tests</small>"]
        remote["cube.remote<br/><small>Remote protocol: host and client bridges</small>"]
        tools["codegen · dependencies<br/><small>Generators; BOM</small>"]
    end

    subgraph Store["br.com.wdc.store"]
        domain["domain<br/><small>Models, repositories, criteria</small>"]
        persistence["persistence<br/><small>jOOQ + generated classes</small>"]
        api["api<br/><small>The actions: contract, codecs, OpenAPI annotations</small>"]
        apiImpl["api.impl<br/><small>The actions' implementations (server)</small>"]
        presentation["presentation<br/><small>Presenters, Scopes, navigation</small>"]
        scripts["scripts<br/><small>DDL (DBCreate, DBReset), code generators</small>"]
        design["design<br/><small>Design tokens (tokens.json)</small>"]
        i18n["i18n<br/><small>UI texts, en-US and pt-BR</small>"]
        docker["docker<br/><small>Two instances: compose</small>"]
        backend["backend<br/><small>Javalin 7 + Virtual Threads (fat JAR)</small>"]
        tests["tests<br/><small>Unit and workflow tests</small>"]

        subgraph ViewReact["view.remote"]
            reactHost["remote.host<br/><small>Views + security (server)</small>"]
            reactShellReact["remote.shell.react<br/><small>React/TypeScript frontend</small>"]
            reactShellFlutter["remote.shell.flutter<br/><small>Flutter frontend (iOS/Android/Desktop/Web)</small>"]
            reactShellTeavm["remote.shell.teavm<br/><small>TeaVM frontend (WebSocket)</small>"]
        end

        viewVaadin["view.vaadin<br/><small>Vaadin 25 server-side</small>"]
        viewSwt["view.swt<br/><small>Eclipse SWT</small>"]
        viewTeavm["view.teavm<br/><small>TeaVM + Tauri (Web/Desktop/Android/iOS)</small>"]
    end

    fontes --> Framework
    fontes --> Store
```

### Framework

| Module | Description |
|--------|-----------|
| **framework.dependencies** | The BOM: the versions of the framework modules and of their dependencies |
| **framework.commons** | Functional interfaces with checked exceptions, logging (`Log`), serialization, cryptography (`ChannelCrypto`), the client's language and time zone (`ClientLocale`), the scheduler (`ScheduledExecutor`, `ThreadScheduledExecutor`), the folding of text (`Words`), ISO texts (`IsoText`), sort terms (`SortTerm`), page counts (`PageCount`), utilities |
| **framework.domain** | Generic domain abstractions: `Repository`, `Page`, `Criteria`/`Criterion`, `Projection*` (values by `PV`), base exceptions, security contracts, `AppConfig`, `TransactionService` |
| **framework.persistence** | CMT-style transactions over a `DataSource`, JTA or plain JDBC (`TransactionServiceImpl`, `TransactionScope`) |
| **framework.jooq** | Declarative queries over jOOQ with JSON projection (`JsonQuery`, `JsonQueryBuilder`: `fetchAndCount`, `aggregate`, `distinctValues`), `CriterionTranslator`, `ChangedColumns` (an UPDATE of what changed), `NewColumns` (an INSERT of the fields it carries), `TransactionAwareConnectionProvider` |
| **framework.migration** | Schema migrations, each step once (`Migration`, `MigrationRunner`) |
| **framework.api** | The contract of the actions: `ApiAction`/`ActionContract`, `ActionRunner` and its REST implementation `HttpActionRunner`, `ApiError`/`ApiException`, `JsonCodec`/`Codecs`, `@JsonRecord`/`@JsonField`; the session actions and the client session (`api.session`); compiles to TeaVM |
| **framework.api.processor** | The annotation processor that writes each `@JsonRecord`'s codec while its module compiles: plain Java, no reflection ([ADR 0134](docs/adr/0134-a-records-codec-is-generated-from-its-components.md)); a `provided` dependency of the contract's module |
| **framework.api.server** | Runs the actions on the server: `ApiCall`, `ApiRegistry`, `LocalActionRunner`, `ApiInvoker`, `ApiDispatcher`, `ApiTasks`, `JavalinApiRoutes`, `OpenApiWriter` |
| **framework.auth** | Sign-in and sessions on the server: `AuthenticationServiceImpl`, the session actions' implementations, the migration of their tables |
| **framework.cube** | Engine of the Cube MVP pattern: `CubeApplication`, `AbstractCubePresenter`, `Scope`/`Prop`, `CubePlace`, `CubeIntent`, `CubeKeys`, `Delivery`, `Dialogs` — no view concept: drawing a scope is up to each rendering technology |
| **framework.cube.session** | `SessionApplication`: an application with a signed-in user and the cycle of its session |
| **framework.cube.test** | Test support for presenters: `TestHost`, `TestViews`, `TestDialogs` |
| **framework.cube.remote** | The remote protocol: the host (`RemoteDispatcher`, `RemoteHosting`) and the client bridges (Java, TeaVM, TypeScript with its React and Solid sides, Flutter) |
| **framework.codegen** | The generators an application runs from its scripts: view contract, texts, design tokens, OpenAPI, jOOQ classes, with their guard checks; JVM only |

### Store — Backend

| Module | Description |
|--------|-----------|
| **domain** | One package per entity (`product`, `user`, `purchase`, `purchaseitem`), each with the fluent entity, its `Criterion`-based criteria and its repository interface (entities and criteria stay on the server, so they have no codec); `Role` (the list of roles), `StoreConfig`, `StoreTransactions` |
| **persistence** | Groups `persistence.impl` — **jOOQ** implementation (type-safe DSL, classes generated in `br.com.wdc.store.persistence.impl.scheme.*` from the schema), `*RepositoryImpl` classes that obtain the `DSLContext` via `StoreDSLContext.BEAN`, the framework's JSON query helpers, `StoreRepositoryBootstrap` for wiring. Server-only: nothing outside the server reaches the repositories |
| **api** | The actions the presenters take, a package per subject (`product`, `purchase`): each one an immutable class with its request fields and a static `CONTRACT` (method, route, parameters, answer, errors), run by the application's runner (`app.actions().run(action)`); the records it answers, `@JsonRecord`, whose codecs are generated at compile time (nested in the action, or in the subject's `XxxStructs` when several actions share them), and an error enum per subject (`ProductStructs.Error`, `PurchaseStructs.Error`). The session actions are the framework's (`api.session`) |
| **api.impl** | One implementation per action (`XxxImpl implements ApiCall`, made for each call from its `ApiContext`, `register(Xxx.CONTRACT, XxxImpl::new)`), registered in its subject's `XxxApiImpls` (`ProductApiImpls`...), which `StoreApiImpls` gathers, with the code several share in `Aux` classes (`AuxProductRows`): it decides who may do what for its use and reaches the repositories directly; the per-address limit of the sign-in actions |
| **design** | The design tokens (W3C `tokens.json`): the palette, spacing, radii and type, generated for every view technology (`GenerateDesignTokens`) — [ADR 0027](docs/adr/0027-design-tokens.md) |
| **i18n** | The UI texts, one catalog per language (en-US, pt-BR); presenters put a `Message` (key + args) in the scopes and each view translates it — [ADR 0028](docs/adr/0028-ui-texts-in-one-catalog.md) |
| **presentation** | `StoreApplication` (subject, cart, `PLACES`), presenter hierarchy (Root → Open/Restricted guards → Login \| Home → Product/Cart/Receipt, with the Products/Purchases panels as segments of Home), scopes with observed `Prop`s, the `UserSession` the presenters call the actions with (`SessionApplication`), `CartManager`, places with `XxxKeys` and navigation by intents |

### Store — Frontend (View Implementations)

> **Core principle:** every implementation uses exactly the same Presenters, Scopes and business rules. Only the rendering layer changes.

| Module | Description |
|--------|-----------|
| **view.remote** | Remote view via the browser — [details](fontes/br.com.wdc.store/br.com.wdc.store.view.remote/README.md) |
| **view.remote / remote.shell.react** | SPA in React 19 + TypeScript + Spectrum Web Components (`@swc-react`), bundled with Vite. Bidirectional WebSocket communication, reconnection management, client-side security |
| **view.remote / remote.shell.flutter** | Flutter 3 + Material Design for iOS, Android, Desktop (macOS) and Web. Bidirectional WebSocket communication, same protocol as React — [details](fontes/br.com.wdc.store/br.com.wdc.store.view.remote/remote.shell.flutter/README.md) |
| **view.remote / remote.shell.teavm** | TeaVM frontend that communicates with the server over WebSocket |
| **view.remote / remote.shell.swt** | Native SWT desktop shell over the same WebSocket: the presenters stay on the server |
| **view.remote / remote.shell.cn1** | Codename One thin shell (Android, iOS, JavaScript) over the same WebSocket |
| **view.remote / remote.shell.probe** | Java probe that runs scenarios against the remote host (load and protocol checks) |
| **backend** | Javalin 7 server with Virtual Threads, WebSocket dispatcher, the actions under `/api`; database H2 (TCP or file) or PostgreSQL. Produces a fat JAR (~50 MB) |
| **view.remote / remote.host** | `StoreApplicationImpl`, whose views come from `framework.cube.remote` (a `RemoteViewImpl` for any scope, found by its `CLASS_ID`), and `RemoteHostBootstrap`, which signs the remote session ids with a key derived from the JWT secret (`RemoteSigningKey`). The channel security (`RemoteAppSecurity`, `RemoteDataSecurity` — HMAC signatures, a key per connection by ECDH + HKDF, AES-GCM) comes from `framework.cube.remote` |
| **view.vaadin** | Server-side web view with Vaadin 25 + Lumo theme + embedded Jetty 12 — [details](fontes/br.com.wdc.store/br.com.wdc.store.view.vaadin/README.md) |
| **view.swt** | Native desktop view with Eclipse SWT 3.136.0 — [details](fontes/br.com.wdc.store/br.com.wdc.store.view.swt/README.md) |
| **view.teavm** | Multiplatform (Web + Desktop + Android + iOS) with TeaVM 0.17 + Tauri 2 + Spectrum Web Components — Java compiled to JS — [details](fontes/br.com.wdc.store/br.com.wdc.store.view.teavm/README.md) |

## Prerequisites

- **Java 25** (LTS)
  - **Temurin 25** or **Microsoft JDK 25** — recommended
- **Maven 3.9+**
- **Node.js 24+** and **pnpm** (the TypeScript projects are one pnpm workspace; `corepack enable` gives the version `fontes/package.json` pins)
- **Flutter 3.x** (for the Flutter frontend — mobile/desktop/web)

## Build

### Backend (Java)

```bash
export JAVA_HOME=<path-to-jdk-25>  # e.g. /Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"

cd fontes
mvn clean package
```

The fat JAR is generated at:
```
fontes/br.com.wdc.cube.backend/target/br.com.wdc.cube.backend-1.0.0.jar
```

### Web frontends (artifacts in `work/deployment/`)

Four frontends compile to static files that the backend serves from
`work/deployment/`. Each one has its own `build.sh`, in a different module; the script
below calls all four in the right order:

```bash
./work/bin/build-frontends.sh             # all
./work/bin/build-frontends.sh react       # a single target
./work/bin/build-frontends.sh --skip-install   # does not reinstall the Maven modules before TeaVM
./work/bin/build-frontends.sh --list      # targets and prerequisites
```

A target whose tool is not installed is **skipped** rather than failing the whole set —
without Flutter on the PATH, the other three are still generated.

> The two TeaVM targets compile against the JARs in `~/.m2`, not against the reactor. Without
> reinstalling the modules first, they **silently** generate an app with the previous version
> of the domain — which opens normally and fails only on the call that changed. That is why the script
> reinstalls by default; `--skip-install` is for when you know `~/.m2` is up to date.

| Target | Module | Tool | Destination |
|------|--------|-----------|---------|
| `react` | `view.remote/remote.shell.react` | Node 24+ / pnpm | `work/deployment/remote.shell.react` |
| `flutter` | `view.remote/remote.shell.flutter/flutter.web` | Flutter 3.x | `work/deployment/remote.shell.flutter` |
| `teavm.shell` | `view.remote/remote.shell.teavm` | Maven + `JAVA25_HOME` | `work/deployment/remote.shell.teavm` |
| `teavm.web` | `view.teavm/teavm.web` | Maven + `JAVA25_HOME` | `work/deployment/teavm.web` |

`work/deployment/openapi` is a static page — it has no build. It is the API's interactive documentation (Swagger UI over the `/openapi.json` the backend publishes): the bar at the top signs in with SCRAM, shows the access token, to copy for `curl` or any other client (`Copy as header` gives the whole `Authorization: Bearer …` line), and renews it a minute before it expires; Swagger UI's calls carry it.

For development, each module also has its own watch mode
(`pnpm run watch` in React, `watch.sh` in the two TeaVM modules and in `flutter.web`), which
recompiles without going through this script.

### Frontend (Flutter — mobile/desktop)

```bash
cd fontes/br.com.wdc.store/br.com.wdc.store.view.remote/remote.shell.flutter/flutter.mobile

# List available devices
./deploy.sh list

# Run on the iOS simulator (iPhone)
./deploy.sh run ios-sim

# Run on the Android emulator
./deploy.sh run android-emu
```

The deploy script supports the targets: `ios`, `ios-sim`, `ipad-sim`, `android`, `android-emu`, `android-tablet-emu`, `all`.

## Running

### React Version (Web)

```bash
# The example configuration points to H2 in TCP mode: start the H2 server first
./work/bin/start-h2-server.sh

# Via script (runs from work/ and builds the JAR if it is missing)
./work/bin/start-server.sh [port]

# Or directly, with the work directory (--workdir= or STORE_WORKDIR; there is no default)
java -jar fontes/br.com.wdc.cube.backend/target/br.com.wdc.cube.backend-1.0.0.jar --workdir=work [port]
```

- **Application:** http://localhost:8080
- **Health checks:** http://localhost:8080/health/live and http://localhost:8080/health/ready (see [Operations](#operations))
- **Default port:** 8080 (configurable via `work/config/application.toml`, a CLI argument or the `SERVER_PORT` variable)
- **Configuration:** `work/config/application.toml` is versioned and holds no secret; `work/config/application.local.toml`, read over it and ignored by git, holds the secrets, what belongs to your machine and the development settings, and `application.example.toml` lists every key. The watch scripts' live reload and the database reset need `[server] devMode = true` in `application.local.toml`.

### Flutter Version (Mobile / Desktop / Web)

Requires the Javalin backend running (same port 8080 — WebSocket):

```bash
cd fontes/br.com.wdc.store/br.com.wdc.store.view.remote/remote.shell.flutter/flutter.mobile

# iOS Simulator
./deploy.sh run ios-sim

# Android Emulator (auto-corrects localhost → 10.0.2.2)
./deploy.sh run android-emu

# macOS Desktop
cd ../flutter.desktop
flutter run

# Web (served by the backend at /remote.shell.flutter)
cd ../flutter.web
./build.sh
```

### Vaadin Version (Web — Server-Side)

```bash
export JAVA_HOME=<path-to-jdk-25>
export PATH="$JAVA_HOME/bin:$PATH"

# Fat JAR produced by the build (cd fontes && mvn clean package); the module's work/ is its work directory
cd fontes/br.com.wdc.store/br.com.wdc.store.view.vaadin
java -jar target/br.com.wdc.store.view.vaadin-1.0.0.jar --workdir=work
```

- **Application:** http://localhost:8090 (default of `server.port`; the Vaadin config has its own H2 file database)
- Entirely server-side UI — no custom JavaScript/TypeScript code

## Tests

```bash
cd fontes
mvn test
```

Test structure:

| Base class | Purpose |
|-------------|------------|
| `BaseBusinessTest` | Business logic and repository tests |
| `BasePresentationTest` | Full workflow tests with view mocks |

**CI** (`.github/workflows/ci.yml`) runs on every push and pull request to `main`: `mvn clean install` with its tests, the React, React bridge, Flutter and Codename One tests, the four web frontends, then the compose setup with two instances checked by its `check.py` and by browser checks of the web frontends (Playwright).

## Configuration

Every Java host starts from an explicit **work directory**, given by `--workdir=<folder>` or `STORE_WORKDIR`; without one, or with a folder that does not exist, it refuses to start. Its subfolders are fixed: `config/` (`application.toml`; `application.local.toml`, next to it, overrides its keys), `data/`, `log/`, `tmp/` and `deployment/`. The backend's is the repository's `work/` (`start-server.sh` passes it); the Vaadin and local SWT hosts each have their own `work/` inside their module.

```toml
[database]
# url = "jdbc:h2:file:..."   # default: H2 file database in the data directory
# username = "sa"
# password = "sa"
# reset = false

[server]
# port = 8080    # Javalin only

[security]
# jwt.secret = "..."   # at least 32 bytes; when absent, the backend generates one; the remote signing key derives from it
# refresh.token.ttl.days = 7   # how long a refresh token renews its session

[management]
# token = "..."   # enables GET /metrics (Prometheus format), with Authorization: Bearer <token>

[cluster]
# peers = ["ws://store-a:8080", "ws://store-b:8080"]   # the mesh between instances (needs [security] jwt.secret)
```

## Operations

- **Health:** `GET /health/live` (the process answers; `/health` is the same) and `GET /health/ready` (the database answers too; 503 when it does not, so a load balancer takes the instance out). Both open.
- **Metrics:** `GET /metrics`, Prometheus format, only when `[management] token` is set and with `Authorization: Bearer <token>`: the JVM, every HTTP request by route as declared, sign-ins by outcome, sessions, remote view sessions and messages. Details in the [backend README](fontes/br.com.wdc.cube.backend/README.md#observability).
- **Several instances:** user sessions and sign-in challenges are in the database, so any instance answers for any session; with `[cluster] peers` the instances keep a WebSocket mesh and tell each other the sessions, product images and remote view sessions that change. What they share and how to route them: [running-several-instances.md](docs/running-several-instances.md); a compose setup with two instances, PostgreSQL, nginx and Prometheus: [`br.com.wdc.store.docker`](fontes/br.com.wdc.store/br.com.wdc.store.docker/README.md).

## Security (RBAC)

The system implements authentication and authorization in multiple layers:

### Authentication — SCRAM-SHA-256

```
Client                                     Server
  │                                          │
  │──── POST /api/auth/challenge ──────────→│  Nonce for this user (single-use, 60 s)
  │     { userName }                         │  + the salt and iterations of its verifier
  │←─── { nonce, salt, iterations } ────────│
  │                                          │
  │  SaltedPassword = PBKDF2(MD5(password),  │
  │                          salt, iterations)
  │  proof = ClientKey XOR                   │
  │          HMAC(StoredKey, "n=user,r=nonce")
  │                                          │
  │──── POST /api/auth/login ──────────────→│  Checks the proof against the stored
  │     { userName, proof, nonce }           │  SCRAM verifier; creates session + JWT
  │←─── { user, accessToken, refreshToken,  │
  │       expiresAt, serverSignature } ─────│
  │                                          │
  │  checks serverSignature: the server      │
  │  holds the user's verifier               │
  │                                          │
  │──── Bearer token on the actions ───────→│  ApiDispatcher resolves the JWT's session
```

The password never travels, and the database holds only SCRAM-SHA-256 verifiers, from which no one can sign in. Five failed sign-ins in a row make the account wait (30 s, doubling up to 15 min), and the sign-in actions are limited per client address; both answer 429 with `Retry-After`. Details: [security-architecture.md](docs/security-architecture.md#sign-in-with-scram-sha-256).

### Authorization — per action

Each action decides who may take it, for its one use, in its implementation ([ADR 0041](docs/adr/0041-presenters-reach-the-server-through-actions.md)): no action is open without a session but the session ones (the challenge, the sign-in, its resumption and renewal, the sign-out), and the product images are a route of their own, not an action; a purchase is recorded for the user of the session, whatever the request says; a receipt and the list of purchases are only the signed-in user's own. The same rule holds wherever the presenter runs, since the server runs the same implementation for a presenter in the process and for a call over REST. The repositories are not reachable from outside the server.

A change of a user's login, password or roles, or the user's deletion, ends the user's sessions on every instance; the next action of a presentation signed in as that user answers `SESSION_EXPIRED`, and it signs out. Roles: ADMIN, CUSTOMER, MANAGER. Details: [docs/security-architecture.md](docs/security-architecture.md).

### Security Layers

| Layer | Component | Responsibility |
|--------|-----------|-----------------|
| **HTTP** | `ApiDispatcher` (`framework.api.server`) | Resolves the Bearer JWT to its session, refuses an action that is not public without one, answers each failure by its code |
| **Action** | `XxxImpl` (`store.api.impl`) | Decides who may take the action for its use, and what it reaches |
| **Transport** | `RemoteAppSecurity` / `RemoteDataSecurity` (`framework.cube.remote`), `ChannelCrypto` (`framework.commons`) | A key per connection (ECDH P-256, HKDF), AES-256-GCM per value; HMAC-SHA256 signatures |

### Configuration

```toml
[security]
jwt.secret = "a-long-random-secret"   # the example: refused; make one with `openssl rand -hex 32`
```

A configured `jwt.secret` is the one used; one shorter than 32 bytes, or the example's text (spaces around it included), stops the start. The key that signs the remote view's session ids derives from it (`RemoteSigningKey`), so changing it ends those too. With none, the backend generates a random one on its first start (48 bytes, in Base64), keeps it in `config/jwt.secret` (not committed, readable by its owner only) with a warning in the log, and reads it there on the next starts; two starts at once keep the same one. With `[cluster] peers` none is generated: the instances of a mesh are all given the same one, and the backend does not start without it.

## Naming Conventions

| Type | Pattern | Example |
|------|--------|---------|
| jOOQ table (generated) | `En` + `Entity` | `EnProduct` / `EN_PRODUCT` |
| View State | `*Scope` | `ProductScope` |
| View Impl | `*ViewImpl` | `RemoteViewImpl` |
| Presenter | `*Presenter` | `CartPresenter` |
| Repository | `*RepositoryImpl` | `UserRepositoryImpl` |
| Criteria | `*Criteria` | `ProductCriteria` |
| Criteria applier | `ApplyConditions` (inner class of each `*RepositoryImpl`) | `ProductRepositoryImpl.ApplyConditions` |

## Main Dependencies

| Category | Technology | Version |
|-----------|-----------|--------|
| Language | Java (Temurin/Microsoft) | 25 (framework modules: release 21) |
| Build | Maven | 3.9+ |
| HTTP server | Javalin | 7.3.0 |
| Web UI (server-side) | Vaadin | 25.4.1 |
| Servlet Container | Jetty | 12 |
| Desktop UI (native) | Eclipse SWT (Cocoa macOS aarch64) | 3.136.0 |
| Mobile/Desktop/Web | Flutter + Dart | 3.x |
| Database (the demo runs on either) | H2 / PostgreSQL | 2.6.260 / 18 (JDBC 42.7.15) |
| Data access | jOOQ | 3.21.10 |
| Serialization | Gson | 2.15.0 |
| Logging | SLF4J + Logback | 2.0.20 / 1.6.10 |
| Tests | JUnit | 4.13.2 |
| Frontend | React | 19 |
| UI Components | Spectrum Web Components (`@swc-react`) | 1.12 |
| Bundler | Vite | 8.4 |
| Language (frontend) | TypeScript | ES2024 |

## License

This project is distributed under the [MIT License](https://github.com/mrcdom/wdc-cube-java/blob/main/LICENSE).

Copyright (c) 2026 Marcelo Domingos / WeDoCode Consultoria LTDA
