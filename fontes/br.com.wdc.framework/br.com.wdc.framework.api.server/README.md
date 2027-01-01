# framework-api-server — the actions on the server

`io.github.mrcdom.wdc.java:framework-api-server` runs the actions of [framework-api](../br.com.wdc.framework.api/README.md) on the server: one implementation per contract, run in the same process for the presenters there, and published over REST for every other client. Both paths end in the same `ApiInvoker`, which resolves the user, opens the transaction of a write and lets out only the errors the action declares ([ADR 0060](../../../docs/adr/0060-an-action-declares-its-contract-and-the-application-runs-it.md), [ADR 0061](../../../docs/adr/0061-a-failure-says-only-what-the-action-declares-and-a-write-that-gives-credentials-keeps-no-answer.md)).

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-api-server</artifactId>
</dependency>
```

It depends on `framework-api`, `framework-domain` (transactions, `SecurityContext`, the domain's exceptions) and Swagger's models. Javalin is optional: only the `javalin` package needs it. The module is server-only.

> How to write an action and its implementation: [Writing an action](../docs/actions-guide.md).

## Classes

| Class | Responsibility |
|-------|----------------|
| `ApiCall<A, B>` | The implementation of an action, made for each call from its context by the factory it is registered with (`register(contract, XxxImpl::new)`; what every call shares goes in the factory): the call's state in final fields, `run(action)` answers the body alone. `registerOwnTransactions(contract, factory)` registers one that keeps its own transactions; each is a class of its own, made before any transaction opens |
| `ApiContext` | One call's context: `user()`, `requireUser()`, `requireRole(roles)`, `clientAddress()`, `language()`, `zone()`, `clock()`, `today()`, `header(name, value)`, `progress(action)` |
| `ApiRegistry` | One implementation per contract (`register`, by a factory); `requireExactly(contracts)` validates them and starts it, refusing an action without an implementation, one not declared, a route taken twice, a reporting mismatch and a route under `/tasks` |
| `ApiInvoker` | Runs an implementation: refuses an action that is not public without a user, runs a write in the module's transaction (`TransactionService.requiredCall`), translates the domain's exceptions and answers `api.INTERNAL` for anything the action does not declare. `setLocales` gives it the server's languages |
| `ApiAuthenticator` | Tells the user (`SecurityContext`) of an access token |
| `LocalActionRunner` | The `ActionRunner` of a presentation in the process: the user resolved from the session's token at each call, renewed once when expired; `throughCodecs` sends the action and the answer through the codecs, as over REST |
| `ApiDispatcher` | Neutral HTTP (`ApiRequest` in, `ApiResponse` out): finds the contract by route and method, reads the token, the action and the body, runs the invoker, writes the answer or the `ApiErrorBody`; a `405` with `Allow` |
| `IdempotentWrites` | Package-private, inside the dispatcher: a write's answer kept for two minutes per owner, `X-Request-Id` and call; a copy still running past 30 s is `409 api.IN_PROGRESS` |
| `ApiTasks` | The tasks of the actions that report, for a request with `Prefer: respond-async`: `202` at once, followed with `GET`/`DELETE /tasks/<id>` by its owner; kept 2 minutes, 4 per user until their answers are read or past their time, 10,000 in all (when full, those read or past their time go first); a public action's task is its client's. Runs on the server's scheduler; `close()` on clean-up |
| `ApiLocales` | The languages the server answers in and its default zone and clock: `of(default, others...)`, `withTimeZone`, `withClock`; resolves what the client told (`Accept-Language`, `X-Time-Zone`) |
| `DatabaseOutage` | Whether a failure is the database out of reach: `api.UNAVAILABLE` instead of `api.INTERNAL` |
| `OpenApiWriter` | The OpenAPI 3.0.3 document of a list of contracts (`toJson`, `document`), with the `@Schema` and `@JsonField` (required, nullable) of their records; `security: []` on a public operation, the task routes (`TaskFollow`, `TaskStop`) and an `<Action>Task` schema for an action that reports |
| `javalin.JavalinApiRoutes` | Publishes the dispatcher at `<prefix>/api` (`configure`), one route per contract, with the security, cache and `Server-Timing` headers and the whole body received first (413 with the API's body past the server's limit; another refusal of the web server, with the error its status means); `beside` answers another route the same way (a product's image); `document` serves the OpenAPI JSON; `answerFailure` answers an unhandled failure with the API's body |
| `javalin.Cors`, `javalin.CorsSettings` | A server's CORS: an allowed origin gets the headers, another is served without them; origins compared by their parts (`https://x:443` is `https://x`), the server's own judged by `Host`; `allows` for a remote view's socket, `addVary` for a route that varies by another header ([ADR 0166](../../../docs/adr/0166-cors-is-the-frameworks-and-an-origin-is-compared-by-its-parts.md)) |
| `javalin.ClientAddress` | Makes `ctx.ip()` the client's address, believing `X-Real-IP` only from the `TrustedProxies` |

## Wiring

The Store's backend builds the registry in `StoreApiImpls.registry` (`br.com.wdc.store.api.impl`):

```java
var registry = new ApiRegistry(StoreTransactions.BEAN::get, authenticator);
ProductApiImpls.register(registry);
PurchaseApiImpls.register(registry);
SessionApiImpls.register(registry, StoreConfig::getAuthRequestsPerMinute);
registry.requireExactly(StoreApi.ALL);
registry.invoker()
        .setLocales(ApiLocales.of(StoreMessages.DEFAULT_LANGUAGE, StoreMessages.LANGUAGES));
```

Then `BusinessContext` (`br.com.wdc.cube.backend`) makes the dispatcher with its tasks and publishes both on Javalin:

```java
this.apiRegistry = StoreApiImpls.start(cleanUp);
var tasks = new ApiTasks(this.scheduler);
cleanUp.push(tasks::close);
this.apiDispatcher = new ApiDispatcher(apiRegistry, tasks);

// in Javalin.create(config -> ...)
ClientAddress.install(config, trustedProxies);
JavalinApiRoutes.configure(config, prefix, apiRegistry, apiDispatcher);
var document = StoreCodegen.openApiJson(apiRegistry.contracts(), prefix + "/api");   // OpenApiWriter underneath
JavalinApiRoutes.document(config, prefix + "/openapi.json", document);
```

A presentation that runs in the server's process gets a `LocalActionRunner` over the same invoker:

```java
new LocalActionRunner(registry.invoker(), session, false, clientAddress, locale, clock)
```

Each action then runs at the application's clock (`clock` asks `app.clock()`), in the call's time zone; without one, at the server's.

## See also

- [Writing an action](../docs/actions-guide.md), [the security guide](../docs/security-guide.md).
- ADRs: [0050](../../../docs/adr/0050-an-action-for-some-roles-declares-and-checks-them.md) (roles), [0065](../../../docs/adr/0065-the-api-refuses-what-it-documents-and-keeps-its-secret-in-a-file-of-its-own.md) (what the API refuses), [0101](../../../docs/adr/0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md) (language and time zone), [0116](../../../docs/adr/0116-a-long-action-reports-how-far-it-got-to-its-caller.md) (tasks), [0128](../../../docs/adr/0128-the-actions-a-presentation-runs-in-its-process-run-at-its-clock.md) (the application's clock), [0137](../../../docs/adr/0137-an-implementation-is-made-for-each-call.md) (an implementation made per call).
