# fontes/

Source code root of the **WDC Store** project — a reference e-commerce application built with the **Cube MVP** architecture on Java 25.

---

## Structure

```mermaid
graph TD
    fontes["fontes/"]
    pom["pom.xml — aggregator POM (reactor)"]
    formatter["wedocode-java-formatter.xml — IDE formatting"]

    subgraph Framework["br.com.wdc.framework — Reusable infrastructure"]
        fwCommons["commons — General utilities"]
        fwDomain["domain — Generic domain abstractions"]
        fwJooq["jooq — jOOQ query helpers"]
        fwPersistence["persistence — Transactions (JTA/JDBC)"]
        fwMigration["migration — Schema migrations"]
        fwApi["api — The actions' contract (compiles to TeaVM)"]
        fwApiServer["api.server — Runs the actions on the server"]
        fwAuth["auth — Sign-in and sessions on the server"]
        fwCube["cube — Cube MVP engine"]
        fwCubeSession["cube.session — An application with a signed-in user"]
        fwCubeTest["cube.test — Test support for presenters"]
        fwCubeRemote["cube.remote — Remote protocol (backend + bridges)"]
        fwCodegen["codegen — The generators"]
        fwDeps["dependencies — Version BOM"]
    end

    subgraph Store["br.com.wdc.store — E-commerce"]
        domain["domain — Entities, criteria, repositories"]
        persistence["persistence.impl — jOOQ repositories (H2, PostgreSQL)"]
        api["api — The actions the presenters call"]
        apiImpl["api.impl — The actions' implementations (server)"]
        presentation["presentation — Cube MVP presenters"]
        scripts["scripts — DDL, seed, reset, code generators"]
        design["design — Design tokens"]
        i18n["i18n — UI texts (en-US, pt-BR)"]
        docker["docker — Two instances (compose)"]
        tests["tests — JUnit 4"]
        viewReact["view.remote — React 19 + WebSocket"]
        viewVaadin["view.vaadin — Vaadin 25 + Jetty 12 + Lumo"]
        viewSwt["view.swt — Eclipse SWT (Native Desktop)"]
        viewTeavm["view.teavm — TeaVM + Tauri (Web, Desktop, Android, iOS)"]
    end

    fontes --> pom
    fontes --> formatter
    fontes --> Framework
    fontes --> Store
    fontes --> backend["br.com.wdc.cube.backend — Javalin 7 + Virtual Threads (fat JAR)"]
```

---

## Framework Modules (`br.com.wdc.framework`)

| Module | Purpose |
|--------|-----------|
| **dependencies** | The BOM: the versions of the framework modules and of their dependencies |
| **commons** | Functional interfaces with checked exceptions, logging (`Log`), serialization, cryptography (`ChannelCrypto`), the client's language and time zone (`ClientLocale`), the scheduler (`ScheduledExecutor`, `ThreadScheduledExecutor`), the folding of text (`Words`), ISO texts (`IsoText`), sort terms (`SortTerm`), page counts (`PageCount`), utilities |
| **domain** | Generic domain abstractions: `Repository`, `Page`, `Criteria`/`Criterion`, `Projection*` (values by `PV`), base exceptions, security contracts, `AppConfig`, `TransactionService` |
| **persistence** | CMT-style transactions over a `DataSource`, JTA or plain JDBC (`TransactionServiceImpl`, `TransactionScope`) |
| **jooq** | Declarative queries over jOOQ with JSON projection (`JsonQuery`, `JsonQueryBuilder`: `fetchAndCount`, `aggregate`, `distinctValues`), `CriterionTranslator`, `ChangedColumns` (an UPDATE of what changed), `NewColumns` (an INSERT of the fields it carries), `TransactionAwareConnectionProvider` |
| **migration** | Schema migrations, each step once (`Migration`, `MigrationRunner`) |
| **api** | The contract of the actions: `ApiAction`/`ActionContract`, `ActionRunner` and its REST implementation `HttpActionRunner`, `ApiError`/`ApiException`, `JsonCodec`/`Codecs`, `@JsonRecord`/`@JsonField`; the session actions and the client session (`api.session`); compiles to TeaVM |
| **api.processor** | The annotation processor that writes each `@JsonRecord`'s codec at compile time, with no reflection ([ADR 0134](../docs/adr/0134-a-records-codec-is-generated-from-its-components.md)) |
| **api.server** | Runs the actions on the server: `ApiCall`, `ApiRegistry`, `LocalActionRunner`, `ApiInvoker`, `ApiDispatcher`, `ApiTasks`, `JavalinApiRoutes`, `OpenApiWriter` |
| **auth** | Sign-in and sessions on the server: `AuthenticationServiceImpl`, the session actions' implementations, the migration of their tables |
| **cube** | Engine of the Cube MVP pattern: `CubeApplication`, `AbstractCubePresenter`, `Scope`/`Prop`, `CubePlace`, `CubeIntent`, `CubeKeys`, `Delivery`, `Dialogs` — no view concept: drawing a scope is up to each rendering technology |
| **cube.session** | `SessionApplication`: an application with a signed-in user and the cycle of its session |
| **cube.test** | Test support for presenters: `TestHost`, `TestViews`, `TestDialogs` |
| **cube.remote** | The remote protocol: the host (`RemoteDispatcher`, `RemoteHosting`) and the client bridges (Java, TeaVM, TypeScript with its React and Solid sides, Flutter) |
| **codegen** | The generators an application runs from its scripts: view contract, texts, design tokens, OpenAPI, jOOQ classes, with their guard checks; JVM only |

## Application Modules (`br.com.wdc.store`)

| Module | Layer | Purpose |
|--------|--------|-----------|
| **design** | Design | The design tokens (`tokens.json`), generated for every view technology. |
| **i18n** | Application | The UI texts, one catalog per language (en-US, pt-BR), generated for every view technology. |
| **domain** | Domain | One package per entity (`product`, `user`, `purchase`, `purchaseitem`), each with the entity, its criteria and its repository interface. |
| **persistence.impl** | Infrastructure | Repository implementations with jOOQ (`*RepositoryImpl`) over H2 or PostgreSQL; generated schema classes in `persistence.impl.scheme`. |
| **api** | Application | The actions the presenters call, a package per subject (`product`, `purchase`): request fields and a static `CONTRACT`, run by the application's runner, answer records with their generated codecs, an error enum per subject. The session actions are the framework's (`api.session`). |
| **api.impl** | Server | One implementation per action (`ApiCall`, made for each call from its `ApiContext`), registered in its subject's `XxxApiImpls` (`ProductApiImpls`...), which `StoreApiImpls` gathers, with what several share in `Aux` classes: who may take it, and what it reaches in the repositories. |
| **presentation** | Application | Presenters that orchestrate the screens and reach the server through the actions, connected to the views via Cube MVP. |
| **scripts** | Infrastructure | Table creation DDL, seed data (`DBReset`), test and startup support, the code generators (jOOQ classes, design tokens, UI texts, `docs/openapi.json`). |
| **backend** (`fontes/br.com.wdc.cube.backend`) | Server | Javalin 7 + Virtual Threads, WebSocket dispatcher; database H2 (TCP or file) or PostgreSQL; health and metrics; the mesh between instances (`cluster`). Fat JAR (~50 MB). |
| **docker** | Deployment | Compose setup with two backend instances, PostgreSQL, nginx and Prometheus (not a Maven module). |
| **tests** | Test | JUnit 4 suite: repository tests, the actions (in the process and over REST), presentation workflows, transactions. |
| **view.remote** | UI (Web) | React 19 + Spectrum Web Components frontend (plus Flutter and TeaVM remote shells), bidirectional WebSocket communication; a key agreed per connection (ECDH P-256 + HKDF) with AES-256-GCM, HMAC-SHA256 signatures. |
| **view.vaadin** | UI (Web) | Vaadin 25 + Lumo theme frontend, embedded Jetty 12 server, purely server-side UI with automatic push. |
| **view.swt** | UI (Desktop) | Native desktop frontend with Eclipse SWT 3.136.0 that reuses the same presenters. |
| **view.teavm** | UI (Multiplatform) | Java frontend compiled to JavaScript via TeaVM 0.17, packaged as a native app (Desktop, Android, iOS) via Tauri 2. |

---

## Build

```bash
export JAVA_HOME=<path-to-jdk-25>  # e.g. /Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
cd fontes/
mvn clean install
```

Requirements: **Java 25** (LTS) and **Maven 3.9+**.
