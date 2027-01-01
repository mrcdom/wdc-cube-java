# Putting an application together: the server and the hosts

You wrote screens ([tutorial](tutorial.md)) and actions ([actions guide](actions-guide.md)). This guide makes them run: the process that starts everything, what it hands to whom, and how each kind of host reaches the same presenters.

The examples come from **WDC Store**, the sample application of this repository. Its server is [`BusinessContext`](../../br.com.wdc.cube.backend/src/main/java/br/com/wdc/cube/backend/BusinessContext.java) and [`BackendServer`](../../br.com.wdc.cube.backend/src/main/java/br/com/wdc/cube/backend/BackendServer.java), in the module `br.com.wdc.cube.backend`.

## Contents

1. [The picture](#1-the-picture)
2. [The composition root](#2-the-composition-root)
3. [The scheduler](#3-the-scheduler)
4. [The database](#4-the-database)
5. [Sign-in and sessions](#5-sign-in-and-sessions)
6. [The actions on the server](#6-the-actions-on-the-server)
7. [A remote application](#7-a-remote-application)
8. [Local hosts](#8-local-hosts)
9. [Several instances](#9-several-instances)
10. [Start-up checklist](#10-start-up-checklist)

---

## 1. The picture

This section shows where the presenters, the views and the actions run for each kind of host.

The presenters and their scopes are the same everywhere. A host decides three things: where the presenters run, what draws the scopes, and how an action reaches its implementation.

| Host | Presenters run in | Views drawn by | An action runs through | Between client and server |
|---|---|---|---|---|
| Remote host (React, Flutter, TeaVM shell, Codename One, SWT remote shell) | the server, one `StoreApplicationImpl` per browser tab | the client, from the scopes it receives | `LocalActionRunner`, in the server's process | WebSocket, the remote protocol (`/dispatcher/<route>`, the session id's part before the dot; the whole id goes in the handshake) |
| Vaadin | the Vaadin server, one `StoreVaadinApplication` per UI | Vaadin components on the server | `LocalActionRunner`, in the Vaadin process | Vaadin's own push |
| SWT desktop | the desktop process | SWT widgets | `LocalActionRunner`, in the desktop process | none: the process holds the database |
| teavm.web | the browser, compiled to JavaScript | the DOM, in the browser | `HttpActionRunner`, over REST | HTTP, `/api` |

```mermaid
flowchart LR
    subgraph Browser
        RS["Remote shell<br/>(draws scopes)"]
        TW["teavm.web<br/>(presenters + views)"]
    end
    subgraph Backend["Backend process"]
        RH["RemoteHosting<br/>StoreApplicationImpl"]
        LR["LocalActionRunner"]
        API["JavalinApiRoutes<br/>ApiDispatcher"]
        INV["ApiInvoker<br/>implementations"]
    end
    subgraph Local["Vaadin or SWT process"]
        LP["Presenters + views"]
        LL["LocalActionRunner"]
        LI["ApiInvoker<br/>implementations"]
    end
    DB[("Database")]
    RS -- "WebSocket" --> RH
    RH --> LR --> INV
    TW -- "REST /api" --> API --> INV
    LP --> LL --> LI
    INV --> DB
    LI --> DB
```

Rules:

- Every host runs the same action implementations, with the same checks. Who may do what is decided there, never in a presenter or a view.
- A presenter never reaches a repository. It runs actions through `app.actions()`, and the host decides what that runner is.
- Vaadin and SWT are processes of their own: each starts its own database, its own sign-in and its own actions, as the backend does.

---

## 2. The composition root

This section shows where the wiring lives, how the configuration is found, and how everything started is stopped again.

### BEAN holders, no DI framework

A contract that a host must fill exposes a static holder, an `AtomicReference` named `BEAN` ([ADR 0013](../../../docs/adr/0013-dependency-injection-without-a-framework.md)). Code reads it where it needs it. The **composition root** of each host fills every holder and empties it again on the clean-up.

| Holder | Holds | Filled by |
|---|---|---|
| `StoreDSLContext.BEAN` | the module's jOOQ `DSLContext` | `StoreRepositoryBootstrap.initialize` |
| `StoreTransactions.BEAN` | the module's `TransactionService` | `StoreRepositoryBootstrap.initialize` |
| `ProductRepository.BEAN`, `UserRepository.BEAN`, ... | the repositories | `StoreRepositoryBootstrap.initialize` |
| `AuthenticationService.BEAN` | the sign-in and the sessions | `StoreRepositoryBootstrap.initializeSecurity` |
| `CryptoProvider.BEAN` | the cryptography the password checks use | the composition root itself |
| `ScheduledExecutor.BEAN` | the presenters' timers | the composition root itself |
| `StoreApiImpls.REGISTRY` | the registry of the running actions | `StoreApiImpls.start` |

Infrastructure components take their dependencies in the constructor instead: `TransactionServiceImpl(Supplier<DataSource>)`, `ApiTasks(scheduler)`, `AuthSettings(..., scheduler)`.

### The work directory and the configuration

A host does not start without a **work directory**, given by `--workdir=<folder>` or a variable the application names (the Store's is `STORE_WORKDIR`); the argument wins ([ADR 0025](../../../docs/adr/0025-explicit-work-directory.md)). There is no default. The framework's `WorkDir` (`framework-domain`) reads it and names its folders ([ADR 0161](../../../docs/adr/0161-the-work-directory-is-the-frameworks.md)):

| Folder | Holds |
|---|---|
| `config/` | `application.toml`, `application.local.toml` and `logback.xml` |
| `data/` | the local database and other data kept between runs |
| `log/` | the log files |
| `tmp/` | temporary files |
| `deployment/` | one folder per web client served, at its own context |

`WorkDir.load()` reads `config/application.toml` with `AppConfig.load`, then `application.local.toml` next to it, if present; the local file wins key by key. It makes `data/`, `log/` and `tmp/` when they are missing. Secrets go in the local file, which is not committed.

```java
WorkDir workDir;
try {
    workDir = WorkDir.of(args, System.getenv(), "PETSHOP_WORKDIR");
} catch (IllegalStateException e) {
    System.err.println(e.getMessage());
    System.exit(2);
    return;
}
LogBootstrap.initialize(workDir.dir());
var config = workDir.load();
int port = config.getInt("server.port", DEFAULT_PORT);
```

The Store keeps its folders and settings in `StoreConfig`, made over a `WorkDir` (`StoreConfig.Internals.load(dir)`).

### The clean-up stack

`Defer` holds what to undo, last pushed first. Every action runs even after one fails; the first failure is thrown once all ran, with the later ones suppressed in it. Each step of the start pushes its own undo right after it succeeds:

```java
CryptoProvider.BEAN.set(new JceCryptoProvider());
cleanUp.push(() -> CryptoProvider.BEAN.set(null));
```

The backend keeps one `Defer` for its life and runs it in `stop()`, from a shutdown hook. Vaadin opens it in a `try (var cleanUp = new Defer())`. `absorb(other)` takes over another defer's actions: a method that starts several resources pushes to a defer of its own, so a failure midway undoes only what it started.

Rules:

- One composition root per host. Nothing else sets a `BEAN`, except a test that puts the previous value back.
- Every `set` has its `push(() -> X.BEAN.set(null))`, or a `close()` pushed with it.
- Code refers to the folders through `StoreConfig` (`getDataDir()`, `getDeploymentDir()`, ...), never to a fixed `work/...` path.

---

## 3. The scheduler

This section shows the one scheduler a server makes, and who gets it.

Three parts of the framework work in the background: the remote sessions' registry (its flush and the expiry of sessions), the sign-in (the hourly eviction of expired rows) and the tasks of actions that report. Each receives a `ScheduledExecutor` and refuses to start without one ([ADR 0110](../../../docs/adr/0110-the-background-work-gets-its-scheduler.md)).

A server makes one `ThreadScheduledExecutor` (`framework-commons`), over four virtual threads, so a slow task holds up none of the others ([ADR 0140](../../../docs/adr/0140-the-background-work-runs-on-a-few-threads-and-a-cancel-does-not-interrupt.md)), and closes it on the clean-up:

```java
var scheduler = ThreadScheduledExecutor.ofVirtualThreads("ScheduledTasks");
this.scheduler = scheduler;
ScheduledExecutor.BEAN.set(scheduler);
cleanUp.push(() -> {
    scheduler.close();
    ScheduledExecutor.BEAN.set(null);
    this.scheduler = null;
});
```

| Taker | How it gets the scheduler | What runs on it |
|---|---|---|
| Remote host | `RemoteHostModule.start(scheduler, cleanUp)` | the flush of changed views, the expiry of sessions; `RemoteHosting.forEachApplication` |
| Sign-in | `new AuthSettings(users, secret, dsl, scheduler)` | the hourly eviction; `auth.close()` cancels it |
| Action tasks | `new ApiTasks(scheduler)` | the actions asked with `Prefer: respond-async`, and the sweep of old answers |
| Presenters | `ScheduledExecutor.BEAN` | timers (the cart's message that clears after 3 s) |

`ScheduledExecutor.BEAN` is the application's, for its presenters. The backend publishes the same scheduler there. A local host publishes its own, one that runs a task where its views live (section 8).

A timer fires off the turn of the actions, so its task takes a turn as an action does:

```java
this.pendingErrorClear = ScheduledExecutor.BEAN.get().schedule(() -> this.app.runAction(() -> {
    this.scope.error.clear();
}), Duration.ofSeconds(3));
```

Rules:

- One scheduler per server, closed on its clean-up. Removing a registration cancels its task; `close()` stops them all.
- A presenter starts a timer inside `app.afterCommit(...)`, so a failed navigation does not leave it running.
- A presenter's timer changes the screen inside `app.runAction(...)`.

---

## 4. The database

This section shows how a module gets its connections, its transactions and its schema.

### DataSource and transactions

The pool and the transaction manager are the host's concern: the backend's `SqlDataSourceSupport` makes an Agroal pool, and `JtaSupport` starts Narayana when `application.toml` asks for it. The framework sees only a `javax.sql.DataSource` and `jakarta.transaction`.

```toml
[database]
url = "jdbc:h2:tcp://localhost/./wedocode-store;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
transaction = "jta"     # or "non-jta": plain JDBC, the default
```

```java
var jtaSupport = new JtaSupport(dbPrefix, config);
jtaSupport.init(cleanUp);                        // before the pool, so the pool gets enlisted

var dsSupport = new SqlDataSourceSupport(dbPrefix, config);
var dataSource = dsSupport.init(cleanUp);
jtaSupport.warnIfModeMismatch();

StoreRepositoryBootstrap.initialize(dataSource, dsSupport.isLogEnabled(), dsSupport.getDialect(), cleanUp);
```

### The module's holders

Transactions are per module, with no global holder. `StoreRepositoryBootstrap.initialize` binds the module's `DSLContext` and its `TransactionService` to the DataSource it is handed:

```java
StoreDSLContext.BEAN.set(dslOver(new TransactionAwareConnectionProvider(dataSource), dialect, logSql));

UserRepository.BEAN.set(new UserRepositoryImpl());
ProductRepository.BEAN.set(new ProductRepositoryImpl());
// ...

StoreTransactions.BEAN.set(new TransactionServiceImpl(() -> dataSource));

cleanUp.push(() -> {
    StoreTransactions.BEAN.set(null);
    StoreDSLContext.BEAN.set(null);
    // ...
});
```

`TransactionAwareConnectionProvider` gives a query the connection of the transaction it runs in, or a standalone connection outside one. Repositories never open transactions: the action does. A write action runs inside one transaction of the module, opened by the `ApiInvoker`; the registry gets the module's service as `StoreTransactions.BEAN::get` (section 6).

### Migrations at start

The schema is made and brought up to date at every start ([ADR 0062](../../../docs/adr/0062-the-schema-changes-by-recorded-migrations.md)). `MigrationRunner` (`framework-migration`) runs each step a database has not run yet, and records it in `EN_MIGRATION_LOG` (`MigrationLog.DEFAULT`). A step and its record are one transaction.

The application lists its migrations in order. The Store lists the framework's sign-in tables first:

```java
public List<Migration> migrations() {
    return List.of(
            AuthTables.DEFAULT.migration(dsl),
            new Migration0001Baseline(dsl, connection),
            new Migration0002SessionWithoutKeyPair(dsl),
            // ...
            new Migration0005NonceWidth(dsl));
}
```

A migration names its steps; each step finds out whether there is anything to do:

```java
public final class Migration0005NonceWidth implements Migration {

    @Override
    public List<Step> steps() {
        return List.of(step("step01_widenTheNonce", this::widenTheNonce));
    }

    private void widenTheNonce() {
        dsl.alterTable(EN_AUTH_NONCE)
                .alterColumn(EN_AUTH_NONCE.NONCE)
                .set(SQLDataType.VARCHAR(NONCE_WIDTH)
                        .nullable(false))
                .execute();
    }
}
```

The backend runs `DBCreate` after the bootstrap, because the seed writes through the repositories:

```java
try (var connection = dataSource.getConnection()) {
    var command = new DBCreate()
            .withConnection(connection);
    if (config.getBoolean(dbPrefix + "database.reset", false)) {
        command.withReset();
    }
    command.run();      // the tables missing, then new MigrationRunner(connection).run(migrations()), then the seed
}
```

Rules:

- A schema change is its DDL where the table is made, plus a new migration at the end of the list. A released migration never changes.
- A step checks before it acts: it also runs on a database just made, where it changes nothing.
- A migration that fails stops the start, naming the migration and the step.
- Folded text search needs its own migration, `FoldedText.migration(dsl)` (`framework-jooq`), listed before any query uses it.

---

## 5. Sign-in and sessions

This section shows the three calls that give an application SCRAM sign-in and sessions kept in the database. [The security guide](security-guide.md#sign-in-and-sessions-ready-made) has the full story.

The application implements one interface, `AuthUsers` (find a user by login or by id). The framework keeps the rest: challenges, failures, sessions, persistent sign-ins and tokens. See the [`framework-auth` README](../br.com.wdc.framework.auth/README.md).

```java
public static AuthSettings authSettings(String jwtSecret, ScheduledExecutor scheduler) {
    return new AuthSettings(new StoreAuthUsers(), jwtSecret, StoreDSLContext::current, scheduler)
            .withRefreshTokenTtl(Duration.ofDays(StoreConfig.getRefreshTokenTtlDays()))
            .withMeters(new StoreSecurityMeters());
}

public static void initializeSecurity(String jwtSecret, ScheduledExecutor scheduler, SessionEvents events,
        Defer cleanUp) {
    var service = new AuthenticationServiceImpl(authSettings(jwtSecret, scheduler)
            .withEvents(events));
    AuthenticationService.BEAN.set(service);
    cleanUp.push(() -> {
        service.close();                    // cancels the hourly eviction
        AuthenticationService.BEAN.set(null);
    });
}
```

The six session actions are registered with the application's own (section 6):

```java
SessionApiImpls.register(registry, StoreConfig::getAuthRequestsPerMinute);
```

The JWT secret comes from `[security] jwt.secret`, at least 32 bytes and none of the public examples (`JwtSecretRule`, applied by `AuthSettings`). Without one, `JwtSecretFile.ensure(config)` (`framework-auth`) generates a secret on the first start and keeps it in `config/jwt.secret`; a mesh of instances refuses to start without a configured one.

Rules:

- `AuthTables.migration(dsl)` is in the migration list before anything uses the tables.
- The service is closed on the clean-up.
- The secret is the same on every instance that serves the same clients.

---

## 6. The actions on the server

This section shows how the actions are registered, checked, and published over REST.

### The registry

`ApiRegistry` takes the module's transactions and an authenticator, gets every implementation, and starts with `requireExactly`. An action without an implementation, an implementation not declared, an unsound contract, or two contracts with the same method and route stop the start.

```java
public static ApiRegistry registry(ApiAuthenticator authenticator) {
    var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator);
    ProductApiImpls.register(registry);
    PurchaseApiImpls.register(registry);
    SessionApiImpls.register(registry, StoreConfig::getAuthRequestsPerMinute);
    registry.requireExactly(StoreApi.ALL);
    registry.invoker()
            .setLocales(ApiLocales.of(StoreMessages.DEFAULT_LANGUAGE, StoreMessages.LANGUAGES));
    return registry;
}
```

The authenticator turns an access token into the requester. The Store's reads `AuthenticationService.BEAN` at each call, so the registry can start before the service is installed:

```java
var registry = registry(token -> {
    var service = AuthenticationService.BEAN.get();
    return service == null ? null : service.resolveToken(token);
});
REGISTRY.set(registry);
cleanUp.push(() -> REGISTRY.compareAndSet(registry, null));
```

### The dispatcher and the tasks

`ApiDispatcher` answers HTTP requests: it finds the action by method and route, keeps the answers of writes for their `X-Request-Id`, and hands an action that reports to `ApiTasks` when the client sends `Prefer: respond-async` ([ADR 0116](../../../docs/adr/0116-a-long-action-reports-how-far-it-got-to-its-caller.md)). The tasks live in the instance's memory.

```java
this.apiRegistry = StoreApiImpls.start(cleanUp);
var tasks = new ApiTasks(this.scheduler);
cleanUp.push(tasks::close);
this.apiDispatcher = new ApiDispatcher(apiRegistry, tasks);
```

### The routes

`JavalinApiRoutes` (in `framework-api-server`, Javalin optional) publishes every contract under `<prefix>/api`, reads the whole body first, adds the response headers, and answers a path or method no action has with the API's failure body. The OpenAPI document is written from the same contracts:

```java
public void configureApi(JavalinConfig config, String prefix) {
    JavalinApiRoutes.configure(config, prefix, apiRegistry, apiDispatcher);
    var document = StoreCodegen.openApiJson(apiRegistry.contracts(), prefix + "/api");
    JavalinApiRoutes.document(config, prefix + "/openapi.json", document);
}
```

The backend calls it for `""` and again for each folder under `deployment/`, so every web client reaches `/<context>/api` on its own origin. A route of its own under `/api` (the remote host's `/api/session/init`, and `/<context>/api/session/init`) is registered before all of them, because the web server takes the first route that matches.

### Trusted proxies

The client's address counts for the sign-in's limit per address. Behind a proxy, every connection comes from the proxy, so the backend believes `X-Real-IP` only from the proxies listed in `[server] trustedProxies`:

```java
this.trustedProxies = new TrustedProxies(config == null ? List.of() : config.getList("server.trustedProxies"));
// ...
ClientAddress.install(config, trustedProxies);              // what ctx.ip() answers, for the REST
remoteHost.configure(config, trustedProxies, allowedOrigins); // and for the remote views' sockets
```

Rules:

- Every action is in the application's `ALL` and has one implementation; `requireExactly` proves it at start.
- The registry gets the module's transactions as a supplier: `StoreTransactions.BEAN::get`.
- The `ApiTasks` get the server's scheduler, and are closed on the clean-up.
- Proxies are listed by address or CIDR range, never by host name. None by default.

---

## 7. A remote application

This section shows how presenters run on the server for a client that only draws, over WebSocket.

### The application installs its host

A remote application extends the application's own class and implements `RemoteApplication` ([ADR 0106](../../../docs/adr/0106-a-remote-application-installs-its-host.md)). The hosting hands itself to the factory that makes each session's application ([ADR 0146](../../../docs/adr/0146-a-hosting-hands-itself-to-the-applications-it-makes.md)): the constructor attaches to it and keeps only the support it gives, installs the support's `ClientHost`, and is let go of through that support; what is left is its own. Nothing is static: whoever makes the hosting keeps it, and two hostings in one process (the instances of a cluster's test) stay apart.

```java
public class StoreApplicationImpl extends StoreApplication implements RemoteApplication {

    public static RemoteHosting<StoreApplicationImpl> newHosting(RemoteAppSecurity security, ActionsOf actions) {
        return new RemoteHosting<>(security, (hosting, id) -> new StoreApplicationImpl(id, hosting, actions));
    }

    private final RemoteApplicationSupport support;

    public StoreApplicationImpl(String id, RemoteHosting<StoreApplicationImpl> hosting, ActionsOf actions) {
        super(actions);
        this.support = hosting.attach(this, id);
        this.useHost(this.support.clientHost());
    }

    @Override
    public RemoteApplicationSupport getRemote() {
        return this.support;
    }

    /** A signed-in user's session waits for its client to reconnect, until it expires. */
    @Override
    public boolean keepsSessionWithoutConnection() {
        return this.getSubject() != null;
    }

    @Override
    public void release() {
        this.support.release(super::release);
    }
}
```

| Piece | Does |
|---|---|
| `RemoteHosting<A>` | the registry of sessions, the making of one per new session id (its factory gets the hosting and the id), and `forEachApplication` |
| `RemoteApplicationSupport` | one session: its connection, its views, its storage, its files, its key; `release(releaseApp)` lets it go once and takes it out of the registry |
| `clientHost()` | the cube's client hooks for that session (`ClientHost`): loads on virtual threads, the client's files and ciphered values over the socket, the browser's storage, the signed address, the socket's address |
| `useHost(host)` | installs the hooks, once, in the constructor |
| `keepsSessionWithoutConnection()` | `false`: a closed socket leaves a short grace (`GRACE_AFTER_DROP`), then the session goes; `true`: it waits for the client until it expires |

`StoreApiImpls::actions` makes a `LocalActionRunner` for each session's `UserSession`, with the socket's address and the client's locale asked at each call.

### Configuring and starting the host

`RemoteHostModule` (`remote.backend.javalin`) registers the routes: the WebSocket dispatcher, the session init, the headers of each `index.html` and the downloads. The routes are added while Javalin is configured; the background work starts once the server is built. The Store's `RemoteHostBootstrap` is an instance the backend makes and keeps (`BackendServer` holds it and hands it to its `BusinessContext`), with the hosting and the module in its fields:

```java
public void configure(JavalinConfig config, TrustedProxies proxies, Predicate<String> allowedOrigins) {
    var appConfig = StoreConfig.getConfig();
    // the key that signs session ids and addresses: derived from the JWT secret, the same on every instance
    var security = RemoteAppSecurity.withKey(RemoteSigningKey.from(StoreConfig.getJwtSecret()));
    var hosting = StoreApplicationImpl.newHosting(security)
            .withLimits(appConfig.getInt("server.maxSessions", -1), appConfig.getInt("server.sessionTtlSeconds", -1))
            .withAddressLimits(appConfig.getInt("server.sessionsPerAddress", 50),
                    appConfig.getInt("server.sessionInitsPerMinute", 60));
    var contextPaths = RemoteHostModule.contextPathsUnder(StoreConfig.getDeploymentDir(), "remote.");
    var routes = new RemoteHostModule<>(hosting.registry(), proxies, contextPaths)
            .withAllowedOrigins(allowedOrigins)          // besides the page's own host
            .withTlsRequired(appConfig.getBoolean("server.requireTls", false));
    routes.configure(config);
    this.hosting = hosting;
    this.module = routes;
}

public void start(ScheduledExecutor scheduler, Defer cleanUp) {
    this.module.start(scheduler, cleanUp);  // the flush loop and the expiry checker
}
```

The signing key is `RemoteSigningKey.from(secret, label)` of `remote.backend`: 32 bytes, the same for the same secret, so a page served by one instance and its socket on another accept the same id. The Store wraps it with its own label, `wdc-store/remote-session-ids/v1`.

| Setting | Meaning |
|---|---|
| `[server] maxSessions` | sessions at once; beyond it, `503` on session init and close code `4003` on the socket; `-1` or absent for no limit |
| `[server] sessionTtlSeconds` | how long a signed-in session waits for its client; `-1` or absent for the default (180 s); `0` releases at disconnect |
| `[server] sessionsPerAddress` | live sessions of one client address (the one `TrustedProxies` resolves); beyond it, close code `4003` for that address only; default 50, `0` for no limit |
| `[server] sessionInitsPerMinute` | session inits of one client address per minute; beyond it, `429` with `Retry-After`; default 60, `0` for no limit |
| `[server] requireTls` | refuse (`403`) a socket upgrade that did not come over TLS (an `https` scheme, or `X-Forwarded-Proto: https` from a trusted proxy); a loopback client always passes; default `false`, turn it on in production |

Before every upgrade the module also checks the `Origin` header: one that names neither the request's own host nor an origin `withAllowedOrigins` accepts is refused with `403`, so a page of another site cannot open a session's socket in the user's browser. A client that sends no `Origin` (desktop, mobile) passes. The socket's path carries only the session id's route; the id itself goes in the handshake, so no log of a proxy records it. A socket that sends no handshake within 10 s is closed (`1008`).

### Telling every session

A notice for every live session (a user whose sessions ended) goes through `forEachApplication`, each on the registry's scheduler, and runs inside the session as an action:

```java
public void signOutUser(long userId) {
    var current = this.hosting;     // the one configure made
    if (current != null) {
        current.forEachApplication(app -> app.signOutUser(userId));
    }
}
```

Rules:

- The constructor calls `attach`, then `useHost`; nothing else of the remote side goes in the application.
- The application keeps only its support, and `release()` goes through `this.support.release(super::release)`, so a session is let go once.
- Whoever makes the hosting keeps it in an instance; the listeners of the users' sessions are bound to that instance (`auth.onUserSessionsEnded(remoteHost::signOutUser)`).
- The host's module starts on the server's scheduler; without it, the start fails.
- The signing key derives from a secret every instance shares, under a label the application keeps fixed.

---

## 8. Local hosts

This section shows what a host whose presenters run next to their views must set up itself.

### Vaadin and SWT

Each is a process with its own composition root: [`StoreVaadinMain`](../../br.com.wdc.store/br.com.wdc.store.view.vaadin/src/main/java/br/com/wdc/store/view/vaadin/StoreVaadinMain.java) and [`StoreSwtMain`](../../br.com.wdc.store/br.com.wdc.store.view.swt/swt.desktop/src/main/java/br/com/wdc/store/view/swt/StoreSwtMain.java). Each starts the same pieces as the backend, in the same order, with its own work directory:

```java
var db = LocalDataSource.fromConfig(config, dataDir);
StoreRepositoryBootstrap.initialize(db.dataSource(), config.getBoolean("database.logSql", false),
        db.dialect(), cleanUp);
// ... DBCreate, as in the backend

var executorService = Executors.newScheduledThreadPool(2, Thread.ofVirtual().factory());
var scheduler = new ScheduledExecutorVaadinAdapter(executorService);   // a task runs in the UI that scheduled it
ScheduledExecutor.BEAN.set(scheduler);
cleanUp.push(() -> {
    executorService.shutdownNow();
    ScheduledExecutor.BEAN.set(null);
});

StoreRepositoryBootstrap.initializeSecurity(jwtSecret, scheduler, cleanUp);
StoreApiImpls.start(cleanUp);
```

| | Vaadin | SWT desktop |
|---|---|---|
| Scheduler | `ScheduledExecutorVaadinAdapter`: a task runs in the UI that scheduled it | `ScheduledExecutorSwtAdapter`: a task runs as a presenter action of the window |
| Actions | `super(StoreApiImpls::actions)`: in the process | `super(StoreApiImpls::actions)`: in the process |
| A load off the turn | overrides `startOffTurn` (a virtual thread) and `dispatch` (`ui.access`) | overrides `startOffTurn` (a virtual thread) and `dispatch` (a presenter action of the window) |
| A file the user chose | `app.keepClientFile(name, type, size, content)` from the upload | `app.keepClientFile(path)`, which calls the same |
| JWT secret | required, as the backend | random per run when none is set: sessions last while the window is open |

A local host installs no `ClientHost`; it overrides the hooks it needs, and the others keep their local default. A file it keeps on the application is read there, so the presenter reads it as it would read a remote one.

### teavm.web

teavm.web runs the presenters in the browser, so nothing of the server is in it. Its application runs every action over REST with an `HttpActionRunner`:

```java
public StoreTeaVMApplication(String apiBaseUrl, String shellId) {
    super((session, clientAddress, locale, clock) -> new HttpActionRunner(new FetchApiTransport(apiBaseUrl + "/api"),
            session, locale));
    this.setClientLocale(new ClientLocale(browserLanguage(), browserTimeZone()));
    // ...
    CryptoProvider.BEAN.set(new BrowserCryptoProvider());
    ScheduledExecutor.BEAN.set(new ScheduledExecutorBrowser());
}
```

The runner sends the access token and renews it once when refused, sends `X-Request-Id` on a write and `X-Client-Id` on every call, and the client's `Accept-Language` and `X-Time-Zone`. The backend serves its files from `frontend/teavm.web` and its API at `/teavm.web/api`.

Rules:

- A local server host starts the database, the sign-in and the actions as the backend does, and publishes a scheduler that runs a task where its views live.
- A presenter that reads a chosen file asks the application; the view keeps the file with `keepClientFile`.
- A browser host takes only client modules: the store pom's `no-server-code` rule refuses server code there.
- teavm.web compiles against the JARs in `~/.m2`: `mvn install` before building it.

---

## 9. Several instances

This section points to what changes when several backends serve the same clients.

One instance needs nothing more. For several, read [Running several instances](../../../docs/running-several-instances.md). In short:

- **Shared:** the database (sessions, challenges and failed sign-ins live there) and the configuration, with the same `[security] jwt.secret` everywhere.
- **Kept per instance:** the remote view sessions, the answers of writes, the tasks, the copies of user sessions.
- **The mesh:** with `[cluster] peers`, the instances tell each other the sessions renewed or ended, the users whose sessions ended, the images changed and the remote sessions that moved. It hands the sign-in its `SessionEvents` (`cluster.sessionEvents()`).
- **Routing:** a tab's socket stays on one instance (hash on the session's route in the path); an API client stays on one instance (hash on its `Authorization` header).

---

## 10. Start-up checklist

The order the backend follows, each step with its undo pushed on the clean-up:

- [ ] Resolve the work directory (`--workdir` or `STORE_WORKDIR`) and load `application.toml` with its local overrides.
- [ ] Install `CryptoProvider.BEAN`.
- [ ] Make the scheduler (`ThreadScheduledExecutor.ofVirtualThreads`), publish it in `ScheduledExecutor.BEAN`, push its `close()`.
- [ ] Start JTA if asked, then the DataSource.
- [ ] Bind the module: `StoreRepositoryBootstrap.initialize(dataSource, ...)` (DSLContext, repositories, transactions).
- [ ] Run the migrations and the seed (`DBCreate`), with `AuthTables.migration(dsl)` in the list.
- [ ] Start the registry (`requireExactly(ALL)`), the `ApiTasks` on the scheduler, and the `ApiDispatcher`.
- [ ] Resolve the JWT secret; make the mesh when `[cluster] peers` names instances.
- [ ] Install the sign-in (`AuthenticationServiceImpl` over `AuthSettings`), push its `close()`.
- [ ] Configure Javalin: `ClientAddress.install` with the trusted proxies, the remote host's routes, then the API routes and the OpenAPI document.
- [ ] Start the remote host's background work: `RemoteHostModule.start(scheduler, cleanUp)`.
- [ ] Start the web server, then connect the mesh.
- [ ] Check `/health/ready` (the database) and, with `[management] token`, `/metrics`.

See also: [the security guide](security-guide.md), [the testing guide](testing-guide.md), [the remote protocol](../br.com.wdc.framework.cube.remote/README.md), [ADR 0105](../../../docs/adr/0105-sign-in-and-sessions-are-modules-of-the-framework.md) (sign-in and sessions as modules).
