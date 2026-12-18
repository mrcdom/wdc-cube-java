# 0046. The client side holds no server code, and the build says so

- **Date:** 2026-12-18
- **Status:** Accepted; builds on [0041](0041-presenters-reach-the-server-through-actions.md); amends [0024](0024-scram-sign-in.md) (where `Scram` lives)

## Context

Since [0041](0041-presenters-reach-the-server-through-actions.md) the presenters reach the server only through the actions, and the presentation no longer depended on the store's entities or repositories. Two things were still loose:

- Nothing kept it so. The separation held only because of how the poms were written: one more dependency in the presentation's pom compiled, and a presenter could reach an entity or a repository again.
- The presentation still took `framework-domain`, for one reason: the client's side of the SCRAM sign-in (`Scram`, with `AuthenticationService.ChallengeResult` as its argument). With it came what only the server uses: `Repository`, the criteria, `TransactionService`, the server's `AuthenticationService`.

## Decision

**The SCRAM computation is part of the actions' contract.** `Scram`, `ScramVerifier`, `PasswordUtil`, `CryptoProvider` and `JceCryptoProvider` move from `framework.domain.security` to `framework.api.security`: both sides of the sign-in run them, the client to make its proof, the server to check it. `Scram.respond` takes the challenge's values (nonce, salt, iteration count) instead of `AuthenticationService.ChallengeResult`. What only the server does stays in `framework.domain.security`: `AuthenticationService`, `PasswordVerifiers`, `SecurityContext`; `framework-domain` now depends on `framework-api`.

**The build refuses server code on the client side.** The store's parent pom runs an enforcer rule (`bannedDependencies`, execution `no-server-code`) that fails a module whose classpath, transitively, holds the store's entities and repositories (`store.domain`, `store.persistence`, `persistence.impl`), the actions' implementations (`store.api.impl`) or the server's framework (`framework-domain`, `framework-persistence`, `framework-jooq`, `framework-api-server`, `framework-cube-remote-backend`). It runs in every module that sets `store.serverCodeAllowed` to `false`: the actions' contract (`store.api`), the presentation, and the modules that run presenters or draw views away from the server (teavm.web, teavm.commons, teavm.native, swt.commons, the TeaVM and SWT remote shells, the probe). The hosts that hold the server in the same process (the backend, Vaadin, the SWT desktop, the remote host) are composition roots and keep it.

## Consequences

- A presenter that reaches an entity or a repository does not compile: the classes are not there, and a dependency that would bring them fails the build with the rule's message.
- The presentation depends on the actions' contract, the text catalog and the cube only.
- `framework.api.security` is published API: a consumer of the framework that imported these classes from `framework.domain.security` changes the import, and calls `Scram.respond` with the challenge's values.
