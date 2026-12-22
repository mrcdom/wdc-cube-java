# 0061. A failure says only what the action declares, and a write that gives credentials keeps no answer

- **Date:** 2026-12-22
- **Status:** Accepted; amends [0032](0032-a-call-is-carried-out-once.md) (who owns a kept answer, a copy still being carried out, a write that keeps none) and [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) (the requester of a write; the common errors an action declares)

## Context

The `ApiInvoker` is the one path every action takes, in the process and behind the dispatcher. Reviewing what it lets out found six gaps:

- **The domain's text reached the caller.** An `InvalidRequestException` was answered with the generic text, losing the detail that tells the caller what to fix; a `NotFoundException` or a `TooManyRequestsException` the invoker did not know became `api.INTERNAL`; and the sign-in's wait went out with the domain's own message (`Too many failed sign-ins: try again later`), which is the server's to write in its log, not the client's to read.
- **Any action could answer any common error.** `api.FORBIDDEN`, `api.NOT_FOUND` and `api.TOO_MANY_REQUESTS` say something of the action itself — it checks roles, it looks something up, it counts calls —, yet an implementation answered them whatever its contract declared, and the API's description did not list them.
- **A copy still being carried out escaped the dispatcher.** A copy of a write waits for the first one 30 s, then threw an `IllegalStateException`, which left the dispatcher as the web server's own 500 page.
- **A database out of reach was the server's mistake.** Only an `OfflineException` was `api.UNAVAILABLE`; the connection failure a driver or a pool throws, wrapped by jOOQ, was `api.INTERNAL`, so a client did not know it could try again.
- **The owner of a kept answer was too broad.** A signed-in write was kept for its user alone, so two tabs of the user that chose the same request id shared an answer; a write without a user was kept for the client id alone, so another client that chose the same ids got the first one's answer, a sign-in's tokens included.
- **A sign-in's answer was kept.** A copy of a write that gives credentials (a sign-in, a resume, a renewal) got the first one's tokens back, without its one-time checks.

## Decision

**What leaves an implementation is translated first, then checked against what the action declares; a kept answer belongs to the user and the client, or, without a user, to the client and that very body; and a write that gives credentials keeps none.**

- **The domain's failures, with the item's own text.** The invoker turns an `AccessDeniedException` into `api.FORBIDDEN`, a `NotFoundException` into `api.NOT_FOUND`, a `TooManyRequestsException` into `api.TOO_MANY_REQUESTS` (with its `seconds`, when it knows them), each with the text of the `Api.Error` itself, never the exception's message. An `InvalidRequestException` is `api.INVALID_INPUT` and keeps its detail: it says what to change in the request. The sign-in actions let the domain's wait reach the invoker as it is, and the per-address limit answers the code's text too.
- **The data out of reach is `api.UNAVAILABLE`.** `DatabaseOutage.isOutage` (`framework.api.server`, never in the TeaVM-safe contract) looks along the causes, and along an `SQLException`'s `getNextException` chain, for an `OfflineException`, an `SQLTransientConnectionException`, an `SQLNonTransientConnectionException`, an SQL state of class `08` but for `08P01` (a protocol violation, which a client's mistake can cause), or `57P01` to `57P03` (the server shutting down or restarting). A `ConnectException` outside the driver — another service — is not the database. It is logged as a warning. The resolution of the access token goes through the same translation.
- **Three common errors are declared by the action.** `Api.Error.isDeclaredByTheAction()` marks `FORBIDDEN`, `NOT_FOUND` and `TOO_MANY_REQUESTS`: an implementation answers one only when its contract lists it, otherwise the invoker logs it and answers `api.INTERNAL`. The check runs after the translation, so a domain exception the action does not declare is `api.INTERNAL` too. `SESSION_EXPIRED`, `INVALID_INPUT`, `UNAVAILABLE` and `INTERNAL` stay answerable by any action, and a client keeps accepting every `Api.Error` from any action: the server answers them around the action as well (no such route, the database down while a token is read). The Store's actions declare what they answer: `api.TOO_MANY_REQUESTS` on the challenge, the sign-in, the resume and the renewal, `api.FORBIDDEN` on the price change; none answers `api.NOT_FOUND` (a product's or a purchase's absence is an error of its own subject).
- **A copy still being carried out is `409 api.IN_PROGRESS`.** It is a new item of `Api.Error`; sent again later, the copy gets the first one's answer. The OpenAPI document lists it on every write that keeps its answer; within a status, the action's declared errors come first, then the common ones.
- **The owner of a kept answer.** A signed-in write is kept for `user:<id>/client:<X-Client-Id>` (`user:<id>` when the client does not name itself); a write without a user for `client:<X-Client-Id>`, and the SHA-256 of its body enters the key, so the answer goes back only to a copy of the same request. Never the address. Without a client id and without a user, the write runs as it comes. The client sends `X-Request-Id` only on writes.
- **A write that gives credentials keeps no answer.** `ActionContract.keepNoAnswer()` marks it, and `keepsAnswer()` is false for it (and for every read): the Store's `SignIn`, `SessionResume` and `SessionRenew`. A copy is carried out again every time, and its own checks decide (the nonce the first sign-in spent refuses the copy).
- **What stays true.** A write that failed is not kept: its transaction rolled back, and the same call again is carried out. The answer is encoded after the implementation's transaction committed.

## Consequences

- A client reads, for each failure, a code and a text it may show; the domain's wording, and what it may reveal, stays in the server's log.
- A contract tells exactly which of the three an action may answer, and the API's description lists them; an implementation that starts answering one without declaring it is caught as `api.INTERNAL` in its first test.
- A database restart or a pool that ran dry is a failure the client may try again, over REST and in the process alike.
- Two tabs of a user, or two anonymous clients that chose the same ids, no longer share an answer; a copy of a sign-in never gets the first one's tokens.
- A new `Api.Error` item has a text in the catalog of every language (`apiError.api.inProgress`).

## Alternatives considered

- **The 409 in an error body of the web server's own**, outside `Api.Error`. The dispatcher answers every failure as an `ApiErrorBody`, and a client reads its code; a body of another shape would be one more thing for every client to recognize.
- **Keep the sign-in's answer, but only for the same body.** The body of a sign-in is what a captured request carries: a copy of it would still get the tokens without the nonce being checked again.
