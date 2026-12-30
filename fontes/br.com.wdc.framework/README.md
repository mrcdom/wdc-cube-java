# WDC Framework

Reusable infrastructure for Java 21 applications based on the **Cube MVP** pattern.

**New to the framework?** Start with the [guides](docs/README.md): a tutorial that builds one screen end to end, then one guide each for the presentation layer, the actions, security, putting the application together and testing, and a [glossary](docs/glossary.md). This page is the map of the modules.

---

## Modules

```mermaid
graph TD
    fw["br.com.wdc.framework"]

    deps["dependencies<br/><small>BOM — centralized versions</small>"]
    commons["commons<br/><small>Utilities, FP, serialization, logging, crypto</small>"]
    domain["domain<br/><small>Repository, criteria, transactions, security</small>"]
    persistence["persistence<br/><small>Transactions over DataSource/JTA</small>"]
    jooq["jooq<br/><small>JOOQ query builder + JSON projection</small>"]
    api["api<br/><small>The actions' contract, SCRAM (compiles to TeaVM)</small>"]
    apiProcessor["api.processor<br/><small>Writes the records' codecs at compile time</small>"]
    apiServer["api.server<br/><small>Runs the actions on the server</small>"]
    auth["auth<br/><small>Sign-in and sessions on the server</small>"]
    cube["cube<br/><small>Cube MVP engine (presenters, scopes, navigation)</small>"]
    cubeSession["cube.session<br/><small>An application with a signed-in user</small>"]
    cubeTest["cube.test<br/><small>Test support for presenters</small>"]
    cubeRemote["cube.remote<br/><small>Remote protocol (backend + bridges)</small>"]
    migration["migration<br/><small>Schema migrations</small>"]
    codegen["codegen<br/><small>The generators (JVM only)</small>"]

    fw --> deps
    fw --> commons
    fw --> domain
    fw --> persistence
    fw --> jooq
    fw --> api
    fw --> apiProcessor
    fw --> apiServer
    fw --> auth
    fw --> cube
    fw --> cubeSession
    fw --> cubeTest
    fw --> cubeRemote
    fw --> migration
    fw --> codegen
    domain --> commons
    domain --> api
    persistence --> domain
    jooq --> persistence
    api --> commons
    apiProcessor -. writes codecs for .-> api
    apiServer --> api
    apiServer --> domain
    auth --> apiServer
    auth --> persistence
    cube --> commons
    cubeSession --> cube
    cubeSession --> api
    cubeTest --> cube
    cubeRemote --> cube
    migration --> commons
    auth --> migration
```

| Module | Purpose |
|--------|---------|
| [`dependencies`](br.com.wdc.framework.dependencies/) | BOM POM — centralizes the versions of all external dependencies |
| [`commons`](br.com.wdc.framework.commons/) | Functional interfaces, cross-platform logging, extensible serialization, SQL, crypto, the trusted proxies (`TrustedProxies`), the client's language and time zone (`ClientLocale`), utilities |
| [`domain`](br.com.wdc.framework.domain/) | Generic domain abstractions — `Repository`, `Page`, criteria, projections, `TransactionService`, security |
| [`persistence`](br.com.wdc.framework.persistence/) | Neutral persistence support (`javax.sql.DataSource` + `jakarta.transaction`): `TransactionServiceImpl`/`TransactionScope` (JTA or plain JDBC) |
| [`jooq`](br.com.wdc.framework.jooq/) | Declarative query builder over JOOQ with JSON projection and multi-database dialects |
| [`migration`](br.com.wdc.framework.migration/) | Schema migrations: `Migration` (a name and its steps), `MigrationRunner` (each step once, recorded with it in one transaction; on PostgreSQL one instance at a time), `MigrationLog` (`EN_MIGRATION_LOG` unless named) |
| [`api`](br.com.wdc.framework.api/) | The contract of an application's actions — what its presenters ask of the server: `ApiAction` and its `ActionContract` (method, route, typed parameters, body, answer, errors: what the route table, the checks at start and the OpenAPI document read), `ActionRunner` and its REST implementation `HttpActionRunner` (over a `SessionTransport` that sends the token, renews it once, names the client and each write, and tells the client's language and time zone: `Accept-Language`, `X-Time-Zone`; an `ApiAction.Reporting` run with a sink, `run(action, progress)`, is asked as a task and followed, ADR 0116), `ApiSession`, the session actions and the client session that signs in, renews and resumes (`api.session`: `SessionApi.ALL`, `UserSession`), `ApiError`/`ApiException`, `Api.Error`, `ApiReply`/`ApiTiming` (what a call got back, which each contract makes into its `Outcome`), `JsonCodec`/`Codecs`, `@JsonRecord`/`@JsonField`; the SCRAM sign-in both sides run (`Scram`, `ScramVerifier`, `CryptoProvider`); no reflection, so it compiles to TeaVM |
| [`api.processor`](br.com.wdc.framework.api.processor/) | The annotation processor that writes, at compile time, the `JsonCodec` of each `@JsonRecord` from its components (ADR 0134): plain Java with no reflection; a module that declares records takes it as `provided`, with `<proc>full</proc>` |
| [`api.server`](br.com.wdc.framework.api.server/) | Runs the actions on the server: `ApiRegistry` (one implementation per contract, `requireExactly` at start), `LocalActionRunner` (runs an action in the process, through the `ApiInvoker`, with the address its application gives), `ApiInvoker` (the user, the transaction of a write, the errors, and `ApiLocales`, the languages and the default zone the server reads the client's against: `ApiContext.language()`, `zone()`, `clock()`), `ApiDispatcher` (neutral HTTP, a write carried out once per `X-Request-Id` and requester; with `ApiTasks`, an action that reports answers a request that prefers it, `Prefer: respond-async`, with a task followed under `/tasks`, ADR 0116), `JavalinApiRoutes` and `ClientAddress` (`ctx.ip()` the client's, behind a trusted proxy; Javalin optional), `OpenApiWriter` |
| [`auth`](br.com.wdc.framework.auth/) | Sign-in and sessions on the server: `AuthenticationServiceImpl` over an `AuthSettings` (the application's `AuthUsers`, the JWT secret, its `DSLContext`; the table names, `AuthTables`; the refresh window; the notices between instances, `SessionEvents`; the meters, `AuthMeters`; the waits after failed sign-ins, `LoginThrottle.Policy`), the session actions' implementations (`SessionApiImpls.register`, with the per-address limit), and the migration of the four tables (`AuthTables.migration`, PostgreSQL and H2) |
| [`cube`](br.com.wdc.framework.cube/) | Cube MVP pattern engine — hierarchical presenters, scopes, slots, intent-based navigation, the client's language and time zone and a clock tests can fix (`clientLocale()`, `clock()`); no view concept (drawing a scope is up to each rendering technology) |
| [`cube.session`](br.com.wdc.framework.cube.session/) | `SessionApplication`: a cube application with a signed-in user, its `UserSession`, the persistent token in the client's secure storage, and the cycle of a session (`startSession`, `resumeSession`, `undoSignIn`, `endSession`, `sessionLost`) with its hooks (`sessionStarted`, `sessionEnded`, `userRenewed`); compiles to TeaVM |
| [`cube.test`](br.com.wdc.framework.cube.test/) | Test support for presenters, for an application's test scope: `TestHost`, the client an application under test installs (the calls off the turn held and run by the test, answers and reports alike; the history it publishes, `TestHistory`, started at an address and stepped back; storages in memory; a fixed clock and locale), `TestViews` (the view of each scope, by its class) and `TestDialogs` (the dialog on screen answered or closed as the user would) |
| [`cube.remote`](br.com.wdc.framework.cube.remote/) | Remote communication protocol — server (Javalin/WebSocket) and bridges for the clients (Java, TeaVM, TypeScript with its React and Solid sides, Flutter) |
| [`codegen`](br.com.wdc.framework.codegen/) | The generators an application runs from its scripts: `GenerateViewContract`, `GenerateMessages` (plural and select included), `GenerateDesignTokens` (modes included), `GenerateOpenApi`, `GenerateJooqSchema` (PostgreSQL or H2), each over a `Config`, answering `GeneratedFiles` (`write()`, `assertFresh()` for the guard tests); `ScopeChecks`, `PlaceKeysCheck`; JVM only |

---

## Principles

- **Zero DI frameworks** — injection via `AtomicReference<T> BEAN` (static service locator)
- **Cross-platform** — commons, api, cube and cube.session compile for the JVM (Android included) and for JavaScript (TeaVM)
- **No heavy transitive dependencies** — each module declares only the bare minimum
- **Java 21** — records, sealed interfaces, Virtual Threads where applicable. The framework bytecode targets 21 (`maven.compiler.release`) so as not to force a newer version on consumers; the repository's demos and backend compile at 25

## Guides

| Guide | What you get from it |
|---|---|
| [Your first screen, end to end](docs/tutorial.md) | The pieces of one screen, in the order you write them |
| [The presentation layer](docs/presentation-guide.md) | One recipe per thing a screen does |
| [Writing an action](docs/actions-guide.md) | How a screen asks the server for something |
| [Securing an application](docs/security-guide.md) | Sign-in, sessions, and who may take each action |
| [Putting an application together](docs/hosting-guide.md) | The server, the scheduler, the database and the hosts |
| [Testing an application](docs/testing-guide.md) | What to test at which layer |
| [Glossary](docs/glossary.md) | The name of every concept |

## Build

```bash
cd fontes/br.com.wdc.framework
JAVA_HOME=$JAVA25_HOME mvn clean install
```

## Publishing to Maven Central

The modules are published as `io.github.mrcdom.wdc.java:framework-*` (namespace `io.github.mrcdom`, verified through the GitHub account). `framework-parent` does not inherit from the root pom, so framework consumers resolve only this tree, without the demos (`br.com.wdc.store`, `br.com.wdc.cube.backend`).

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.mrcdom.wdc.java</groupId>
            <artifactId>framework-dependencies</artifactId>
            <version>2.0.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

| Directory | artifactId |
|-----------|------------|
| `br.com.wdc.framework.dependencies` | `framework-dependencies` (BOM) |
| `br.com.wdc.framework.commons` | `framework-commons` |
| `br.com.wdc.framework.domain` | `framework-domain` |
| `br.com.wdc.framework.persistence` | `framework-persistence` |
| `br.com.wdc.framework.jooq` | `framework-jooq` |
| `br.com.wdc.framework.migration` | `framework-migration` |
| `br.com.wdc.framework.api` | `framework-api` |
| `br.com.wdc.framework.api.server` | `framework-api-server` |
| `br.com.wdc.framework.auth` | `framework-auth` |
| `br.com.wdc.framework.cube` | `framework-cube` |
| `br.com.wdc.framework.cube.session` | `framework-cube-session` |
| `br.com.wdc.framework.cube.test` | `framework-cube-test` |
| `br.com.wdc.framework.cube.remote/remote.backend` | `framework-cube-remote-backend` |
| `br.com.wdc.framework.cube.remote/remote.backend.javalin` | `framework-cube-remote-backend-javalin` |
| `br.com.wdc.framework.cube.remote/remote.bridge.java` | `framework-cube-remote-bridge-java` |
| `br.com.wdc.framework.cube.remote/remote.bridge.teavm` | `framework-cube-remote-bridge-teavm` |
| `br.com.wdc.framework.codegen` | `framework-codegen` |

`remote.bridge.typescript`, `remote.bridge.react`, `remote.bridge.solid` (TypeScript) and `remote.bridge.flutter` (Dart) are not Maven artifacts and are left out.

Prerequisites, once per machine:

- portal token (central.sonatype.com → *Generate User Token*) in `~/.m2/settings.xml`:

  ```xml
  <server>
      <id>central</id>
      <username>…</username>
      <password>…</password>
  </server>
  ```

- GPG key in `gpg-agent`, published to a keyserver.

Publishing:

```bash
cd fontes/br.com.wdc.framework
JAVA_HOME=$JAVA25_HOME mvn -Prelease clean deploy
```

The `release` profile attaches sources and javadoc, signs everything and uploads the bundle to the portal, where it sits as *validated*; the release is manual (*Publish* at central.sonatype.com → Deployments). To check without uploading: `mvn -Prelease clean verify -Dgpg.skip`. It is worth running after bumping the version, which is the one in `framework-parent` and in the modules' `<parent>` (internal references use `${project.version}`).
