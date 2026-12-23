# WDC Framework — Domain

The **contracts** of the domain, with no technology behind them: what a repository offers, how a query is asked for, how a transaction is opened, and who the requester is. The implementations live elsewhere — jOOQ in `framework.jooq`, transactions in `framework.persistence` — and the code written against these contracts is the server's: the presenters reach it through an application's actions (`framework.api`).

> Full architectural view: [docs/data-layer.md](../../../docs/data-layer.md).

## Dependencies

| Artifact | Role |
|----------|------|
| `framework-commons` | Utilities, serialization, logging |

Nothing else: no JDBC, no jOOQ, no HTTP client. It compiles for the JVM and for JavaScript (TeaVM).

## Packages

| Package | Contents |
|---------|----------|
| `repository` | `ReadOnlyRepository<E, C, K>` — the reads (count, fetch, fetchPage, fetchById); `Repository<E, C, K>` — extends it with insert, update and delete |
| `criteria` | `Criteria` — the fields, and the alternative groups (`anyOf`, server-side only) for a disjunction across fields —, and the field types of a criteria: `Criterion` (eq/ne/in/isNull), `ComparableCriterion` (gt/ge/lt/le/between), `TextCriterion` (like/ilike/containing/startingWith) |
| `projection` | `ProjectionValues`, `ProjectionList`, `ProjectionSet` — which fields (and which slice of a collection) a query loads |
| `pagination` | `Page` |
| `codec` | `ModelCodec` — entity and criteria ↔ JSON |
| `transaction` | `TransactionService` / `TransactionContext` — CMT-style programmatic transactions (`required`, `requiresNew`, ...) and `afterCommit`; `AfterCommitTasks` — the queue and runner its implementations share |
| `security` | `SecurityContext` (who the requester is, and their roles), `AuthenticationService` with its `AuthResult` and `ChallengeResult` (the SCRAM computation and `PasswordVerifiers`, which makes the verifier to store, are in `framework-api`, `api.security`) |
| `config` | `AppConfig` — the TOML configuration the application points it to, with `application.local.toml` over it; `getList` reads one-line arrays |
| `exception` | `BusinessException`, `AccessDeniedException`, `InvalidRequestException`, `ConstraintViolationException`, `NotFoundException`, `OfflineException`, `TooManyRequestsException` |
