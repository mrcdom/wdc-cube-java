# framework-api — the actions' contract

`io.github.mrcdom.wdc.java:framework-api` is what a presenter and a server share: the actions, their contracts, their errors, and the runner that carries an action out over REST. A presenter asks the server for something by running an action; it never learns whether the action ran in the same process or across the network ([ADR 0041](../../../docs/adr/0041-presenters-reach-the-server-through-actions.md), [ADR 0060](../../../docs/adr/0060-an-action-declares-its-contract-and-the-application-runs-it.md)).

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-api</artifactId>
</dependency>
```

It depends on `framework-commons` and on the Swagger annotations (`@Schema`) only. Nothing in it reads classes by reflection: every value is written and read by a `JsonCodec`, generated at compile time for a `@JsonRecord` by [framework-api-processor](../br.com.wdc.framework.api.processor/) (ADR 0134) or written by hand, so the module compiles to the browser with TeaVM. The server side (the registry, the dispatcher, the runner in the process) is [framework-api-server](../br.com.wdc.framework.api.server/README.md).

> How to write an action, step by step: [Writing an action](../docs/actions-guide.md).

## An action

```java
var product = this.app.actions()
        .run(new ProductQuery()
                .withProductId(id))
        .product();
```

The action is an immutable class with its request as private final fields, `withXxx(...)` copies, a nested `Outcome` record and a static `CONTRACT`. The contract says the method, the route, the parameters, the body, the answer and the errors.

## Packages

| Package | Main types |
|---------|-----------|
| `api` | `ApiAction<O>` (and `ApiAction.Reporting<O, P>`, an action that reports its progress); `ActionContract<A, B, O>` — method, route, subject, summary, answer, errors, `path`/`query`/`queryList`/`sortList` parameters, `body`, `reports`, `markPublic`, `keepNoAnswer`, `describe`, `validate()`; `ActionParam`, `ParamType` (`STRING`, `LONG`, `INT`, `DOUBLE`, `BOOLEAN`, `enumOf`, `sortOf`), `ActionBody`, `ActionProgress`, `ActionAnswer` (`of`, `optional`, `listOf`, `bytes`, `none`); `ActionRequest`, `ApiReply`, `ApiTiming` |
| `api` (errors) | `ApiError` (status, message, subject, `code()`), `Api.Error` (the common ones: `SESSION_EXPIRED`, `FORBIDDEN`, `INVALID_INPUT`, `NOT_FOUND`, `METHOD_NOT_ALLOWED`, `IN_PROGRESS`, `TOO_MANY_REQUESTS`, `UNAVAILABLE`, `INTERNAL`; `Api.Error.ofStatus(status)`, what a failure told only by its status means), `ApiException`, `ApiErrorBody` (`{"code", "message", "params"}`) |
| `api` (running) | `ActionRunner` (`run(action)`, `run(action, progress)`); `HttpActionRunner` — over REST, following a task for an action that reports; `ActionTransport`, `SessionTransport` (the token, its renewal, `X-Client-Id`, `X-Request-Id`, `Accept-Language`, `X-Time-Zone`, `Prefer`); `ApiTransport` and `JdkApiTransport` (the JVM's, over `HttpClient`); `ActionCall` (one call as it goes over the wire: method, URI, body, public, bytes, task); `ApiSession` (`ANONYMOUS`, `bearer(token)`) |
| `api` (values) | `JsonCodec<T>`, `Codecs` (`STRING`, `LONG`, `INT`, `DOUBLE`, `BOOLEAN`, `BYTES`, `DATE`, `DATE_TIME`, `TIME`, `VOID`, `listOf`, `enumOf`, `sortTermOf`, `nullable`, `required`), `JsonRecord` and `JsonField` (a record whose codec is generated, and a component's rule: `required`, `name`, `omitNull`, `nullable`), `ApiType`, `HttpMethod`; `Api` holds the headers' names (`REQUEST_ID_HEADER`, `CLIENT_ID_HEADER`, `TIME_ZONE_HEADER`, `PREFER_HEADER`) and `TASKS_ROUTE` |
| `api.session` | the session actions (below) |
| `api.security` | SCRAM-SHA-256 (below) |

## The session actions

`api.session` holds the framework's sign-in and session actions, at fixed routes. An application lists `SessionApi.ALL` with its own actions; `framework-auth` implements them on the server.

| Action | Route | Public | Keeps no answer |
|--------|-------|--------|-----------------|
| `SignInChallenge` | `POST /auth/challenge` | yes | |
| `SignIn` | `POST /auth/login` | yes | yes |
| `SessionResume` | `POST /auth/resume` | yes | yes |
| `SessionRenew` | `POST /auth/refresh` | yes | yes |
| `SignOut` | `POST /auth/logout` | yes | |
| `SessionQuery` | `GET /session` | no | |

`SessionStructs` holds what several of them share (`SessionToken`, `SessionUser` with the user's roles, `SignedIn`) and the subject's error, `SessionStructs.Error.INVALID_CREDENTIALS`.

`UserSession` is the client's session over the application's runner: `signIn(userName, password)` runs the challenge and the SCRAM proof, `resume(persistentToken)` starts from a remembered sign-in, `renew(refused)` renews the access token once when the server refuses it (`onRenewed` tells the application the user's roles now), and `signOut()` ends it.

## SCRAM

`api.security` holds the sign-in's computation, the same on the server and on every client, the browser's included:

| Class | What it does |
|-------|--------------|
| `Scram` | SCRAM-SHA-256 (RFC 5802, RFC 7677): the client's proof (`respond`), the server's check (`verifyProof`) and signature |
| `ScramVerifier` | what the server stores per user: the salt, the iterations and two derived keys; `encode()` / `parse(text)` |
| `PasswordVerifiers` | makes the verifier to store (`fromPassword`, `fromDigest`) |
| `CryptoProvider` | the hashes and HMAC every computation goes through (`CryptoProvider.BEAN`); `JceCryptoProvider` on the JVM |
| `PasswordUtil` | the password's digest the computation starts from |

The full picture is in the [security guide](../docs/security-guide.md).

## See also

- [Writing an action](../docs/actions-guide.md) and [framework-api-server](../br.com.wdc.framework.api.server/README.md).
- ADRs: [0048](../../../docs/adr/0048-an-action-holds-its-own-structures.md) (structures), [0049](../../../docs/adr/0049-an-action-answers-its-outcome.md) (the `Outcome`), [0061](../../../docs/adr/0061-a-failure-says-only-what-the-action-declares-and-a-write-that-gives-credentials-keeps-no-answer.md) (errors and kept answers), [0101](../../../docs/adr/0101-the-client-tells-its-language-and-time-zone-and-the-application-has-a-clock.md) (language and time zone), [0116](../../../docs/adr/0116-a-long-action-reports-how-far-it-got-to-its-caller.md) (progress), [0125](../../../docs/adr/0125-a-lists-order-is-typed-terms-from-the-address-to-the-criteria.md) (sort terms), [0131](../../../docs/adr/0131-a-day-a-moment-and-a-time-are-iso-text-typed-in-every-client.md) (days, moments and times), [0134](../../../docs/adr/0134-a-records-codec-is-generated-from-its-components.md) (generated codecs).
