# 0049. An action answers its `Outcome`: the body, the timing and what the headers carry

- **Date:** 2026-12-18
- **Status:** Accepted; amends [0041](0041-presenters-reach-the-server-through-actions.md); its parts on the `remote` and the binding are superseded by [0060](0060-an-action-declares-its-contract-and-the-application-runs-it.md) (the contract makes the `Outcome`, and a runner carries the action out)

## Context

An action's `run(session)` answered the body of the answer and nothing else. What travels next to the body in an HTTP answer — how long the server took, a value the server tells in a header — had no way to the caller, and putting it in the body would make every answer carry what only some callers read.

## Decision

**Each action declares a record `Outcome`, nested in it, and `run(session)` answers it.**

- The `Outcome`'s first component is the answer's body (`ProductQuery.Outcome(ProductItem product, ApiTiming timing)`); an answer without a body has an `Outcome` that starts with its timing (`SignOut.Outcome(ApiTiming timing)`). The server reads the type of the body from that first component, for `docs/openapi.json`, and refuses an action whose `run` does not answer a record holding an `ApiTiming`.
- `ApiTiming(server, total)`: the time the server took to carry the action out, from the standard `Server-Timing` header (`action;dur=1.234`, in milliseconds, to the microsecond), and the time of the call as a whole, measured by the caller.
- A value the case needs from a header is a component of its own: the implementation sets the header (`context.header("X-...", value)`), and the action's `remote` reads it (`reply.header("X-...")`) into its `Outcome`.
- `HttpCall`'s call answers an `ApiReply` — the body, the timing and the headers, by lower-case name — and the action's `remote` makes the `Outcome` of it, in the same straight line: `return new Outcome(reply.body(), reply.timing());`.
- In the server's process the binding runs the same `remote`, with a call that hands the action to its implementation, so the `Outcome` is made in one place whichever way the action goes: the headers the implementation set reach it as they are, and both times are measured there.
- The implementation still answers the body alone (`ApiImpl<ProductQuery, ProductItem>`); the dispatcher writes `Server-Timing` and the implementation's headers on every answer.

## Consequences

- A caller reads the field it wants: `new ProductQuery().withProductId(id).run(session).product()`.
- Every action has one record more, also the ones with only a body and its timing.
- A header a new case needs changes its action, its `Outcome` and its implementation, and nothing in the framework.
- The transports (`JdkApiTransport`, the browser's) give the answer's headers to the call.
