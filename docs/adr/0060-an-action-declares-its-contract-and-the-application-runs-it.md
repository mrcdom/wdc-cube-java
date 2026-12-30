# 0060. An action declares its contract, and the application holds what runs it

- **Date:** 2026-12-22
- **Status:** Accepted; supersedes the parts of [0041](0041-presenters-reach-the-server-through-actions.md) on the action's `RUN`, its recorded `remote` and the registry's recording, and the parts of [0049](0049-an-action-answers-its-outcome.md) on the `remote` and the binding; amends [0032](0032-a-call-is-carried-out-once.md) (the requester of a write is its user, or its client); amended by [0061](0061-a-failure-says-only-what-the-action-declares-and-a-write-that-gives-credentials-keeps-no-answer.md) (the requester of a write is its user and its client; `api.FORBIDDEN`, `api.NOT_FOUND` and `api.TOO_MANY_REQUESTS` only from an action that declares them), by [0105](0105-sign-in-and-sessions-are-modules-of-the-framework.md) (the client session is the framework's `UserSession`) by [0134](0134-a-records-codec-is-generated-from-its-components.md) (a record's codec is generated from its components) and by [0139](0139-every-implementation-is-made-for-each-call.md) (every implementation is an `ApiCall`, made for each call)

## Context

An action held a static `RUN`, an `AtomicReference<ApiRun<A, A.Outcome>>` that started as its `remote`: a straight-line `HttpCall` saying the method, the route, the values, the body and the answer. The server learned the route table and the OpenAPI document by running every `remote` against a recording call, and bound each `RUN` to its implementation at start. The way an action went was decided by global state: `RUN`, `HttpCall.BEAN`, `SecurityContext.CURRENT`. Two applications in one process could not run the same action two ways, a test changed an action for everyone by setting its `RUN`, and what the contract was existed only as the effect of a method run against a recorder.

The renewal of a session answered the user's roles, and the presentation dropped them. Writes sent again were matched by the client's address, which a proxy or a mobile network changes, and public writes, such as the sign-in, were not matched at all.

## Decision

**An action is an immutable value with a contract it declares; the application holds the runner that carries it out.**

### The action and its contract

- **An action is immutable.** Its request is private final fields; `withXxx(...)` answers a copy with that field changed, and `xxx()` reads it. It implements `ApiAction<Outcome>`, and `contract()` answers its static `CONTRACT`.
- **The contract is a value of its own.** `CONTRACT` is the action's nested `Contract`, an `ActionContract<Action, Body, Outcome>`. It declares the method (`HttpMethod`), the route, the subject, the summary and an optional description, the answer (`ActionAnswer.of(codec, type)`, `optional`, `listOf`, `bytes`, `none`), the errors the action may answer, and whether it is public (`markPublic()`). Its parameters are typed fields (`path`, `query`, `queryList`, with a `ParamType` and a doc; `atLeast`/`atMost` for the document), and its body is one (`body(codec, type, doc)`). The contract writes an action into a request (`write`), reads it back (`read`), and makes the `Outcome` of a reply (`outcome`).
- **The contract checks itself.** `validate()` refuses a route whose variables are not its path parameters, a `GET` with a body, and an error declared twice. A field the request needs and does not carry is refused by the contract or by its codec (`Codecs.required`) with `api.INVALID_INPUT`; the implementations no longer check it by hand.
- **The answer the contract promises is kept.** A success without a body for an answer that is not optional is an `IllegalStateException` that names the action, on either side.

### The runners

- **`ActionRunner.run(action)`** carries an action out and answers its `Outcome`. Each application holds one (`app.actions()`, made by the host from the application's session); there is no global runner.
- **`HttpActionRunner`** (TeaVM-safe) writes the request from the contract and sends it over a transport that holds the credentials (`SessionTransport`): it sends the access token on an action that is not public, renews it once when the server refuses it as expired, and sends `X-Request-Id` on a write, the same id on the try after a renewal. It turns a failure into the `ApiException` of the declared error, or of `Api.Error`, and anything else into `api.INTERNAL`.
- **`LocalActionRunner`** (server only) runs the implementation in the process, through the `ApiInvoker`, with the caller resolved from the session's token on each call. It writes the request from the contract on every call, so what the network refuses the process refuses too. With `throughCodecs` it also reads the action back from that request and the answer back from its JSON, which the contract tests use.
- **`StoreSession`** signs in, renews and signs out through the application's runner; a renewal answers the user's roles, and the application gives them to its subject.

### The server

- **The registry reads the contracts.** `register(CONTRACT, implementation)` takes one implementation per contract; `requireExactly(StoreApi.ALL)` starts it, refusing an action without an implementation, an implementation for an action not declared, an unsound contract, and two contracts with the same method and route. The dispatcher, `JavalinApiRoutes` and `OpenApiWriter` read the same contracts; `docs/openapi.json` comes from `StoreApi.ALL`.
- **No thread-local user.** The implementation gets its user from `ApiContext.user()`, resolved by the invoker for that call; `SecurityContext.CURRENT` is gone.
- **The database out of reach while a token is resolved** answers `503 api.UNAVAILABLE`, not `401`.

### The requester of a write

- **Each client names itself.** An application instance, or a browser tab, makes a random id once and sends it as `X-Client-Id` on every request.
- **A write is matched by its user**, whatever session or token carries it, or, for a public write, by the client id. A sign-in sent again answers what the first one did only to the same client. A public write without a client id is carried out each time.

## Consequences

- A test changes how actions run for one application only: it hands that application a runner (`ActionIntercepts` in the store's tests), and every other application is untouched.
- The route table, the OpenAPI document and the checks at start are read from values, not from a recording of calls.
- An action is a value that can be kept, compared and sent again; a retry is the same action, not the same builder.
- In the process, a price that JSON cannot carry (`NaN`, an infinity) is now `api.INVALID_INPUT`, as over the network, instead of `product.INVALID_PRICE`.
- A write sent again after a renewal of the token, or from another session of the same user, is the same write.
- Each action carries its contract class: a few more lines than the straight-line `remote`, each one a declaration.

## Alternatives considered

- **Keep `RUN` and the recording, and pass the runner only in tests.** The global state stays, and the contract is still known only by running a method against a recorder.
- **Annotations read by reflection** (`@Get("/products/{productId}")` on the action). The contract must compile to TeaVM, which has no reflection; the contract as a value is the same declaration, readable on both sides.
