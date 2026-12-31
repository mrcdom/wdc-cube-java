# 0164. Every implementation is made without the database, in one test

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0163](0163-who-may-is-decided-before-the-transaction.md)

## Context

ADR 0163 has a constructor decide who may and read nothing, and the module's transactions count the ones they begin. A test over the count covers one implementation at a time. An application with a hundred implementations is held by the rule as written and by the sweep that moved its checks. One implementation written later that reads in its constructor, or opens a transaction there, is found by no test.

## Decision

- **`ImplementationChecks` (`framework-api-server`) makes every implementation a registry holds**, once with no user and once with a user who holds no role. Each may refuse (an `ApiException`) or be made. It must not touch the database, and it must not fail otherwise. `madeWithTheDatabase(registry, databaseUses)` names each one that does, with the context; `assertMadeWithoutTheDatabase` fails with them.
- **`databaseUses` is the application's count of what reaches the database:** the transactions begun (`TransactionServiceImpl.transactionsBegun()`) and the connections statements asked for (`TransactionAwareConnectionProvider.connectionsAcquired()`, `framework-jooq`). A read outside a transaction asks for a connection, so it is counted too.
- **The Store runs it over all its actions** (`NoTransactionForARefusalTest.noImplementation_touchesTheDatabase_whenItIsMade`).

## Consequences

- One test holds the rule for every implementation of an application, the ones written later included.
- A constructor that needs more than its context to be made (a value only the database has) is refused by the guard; it belongs in `run`.
