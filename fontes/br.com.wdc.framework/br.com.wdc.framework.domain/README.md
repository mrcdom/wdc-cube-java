# WDC Framework — Domain

The **contracts** of the domain, with no technology behind them: what a repository offers, how a query is asked for, how a transaction is opened, and who the requester is. The implementations live elsewhere — jOOQ in `framework.jooq`, transactions in `framework.persistence` — and the code written against these contracts is the server's: the presenters reach it through an application's actions (`framework.api`).

> Full architectural view: [docs/data-layer.md](../../../docs/data-layer.md).

## Dependencies

| Artifact | Role |
|----------|------|
| `framework-commons` | Utilities, serialization, logging |

Nothing else: no JDBC, no jOOQ, no HTTP client. It is server code: entities and criteria do not travel, and no client's classpath holds it.

## Packages

| Package | Contents |
|---------|----------|
| `repository` | `ReadOnlyRepository<E, C, K>` — the reads (count, fetch, fetchAndCount, fetchPage, fetchById; a page asked past the last answers the last, ADR 0111); `Repository<E, C, K>` — extends it with insert, update (`Repository.changed`) and delete; `DistinctValuesRepository`/`DistinctValues` — a field's values with their counts; `QueryAmbient` — what a query depends on; `RowCap` — at most 1000 rows |
| `criteria` | `Criteria` — the fields, and the alternative groups (`anyOf`, server-side only) for a disjunction across fields —, and the field types of a criteria: `Criterion` (eq/ne/in/isNull), `ComparableCriterion` (gt/ge/lt/le/between), `TextCriterion` (like/ilike/containing/startingWith; folded: flike/containingFolded/startingWithFolded/matchingWords); `Criteria.with(this, field, condition)`, the body of each field's `withXxx(condition)` (ADR 0136), and `Criteria.without(criteria, names...)`; `NormalizerDecomposer` — the JVM's `Normalizer`, which a JVM host installs for the folding (`Words.useDecomposer(NormalizerDecomposer.INSTANCE)`; ADR 0129) |
| `projection` | `ProjectionValues` — the sentinel values, read by a static import of `PV` (`withId(PV.i64)`, ADR 0135), `ProjectionList`, `ProjectionSet` — which fields (and which slice of a collection) a query loads |
| `pagination` | `Page`, `Counted` (a slice and its total) |
| `transaction` | `TransactionService` / `TransactionContext` — CMT-style programmatic transactions (`required`, `requiresNew`, ...) and `afterCommit`; `AfterCommitTasks` — the queue and runner its implementations share |
| `security` | `SecurityContext` (who the requester is, and their roles), `AuthenticationService` with its `AuthResult` and `ChallengeResult` (the SCRAM computation and `PasswordVerifiers`, which makes the verifier to store, are in `framework-api`, `api.security`) |
| `config` | `AppConfig` — the TOML configuration the application points it to, with `application.local.toml` over it; `getList` reads one-line arrays. `WorkDir` — the work directory a host is given (`--workdir=` or a variable), its fixed folders (`config/`, `data/`, `log/`, `tmp/`, `deployment/`) and `load()` |
| `exception` | `BusinessException`, `AccessDeniedException`, `InvalidRequestException`, `ConstraintViolationException`, `NotFoundException`, `OfflineException`, `TooManyRequestsException` |
