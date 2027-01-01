# 0164. Every implementation is made without the database, in one test

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0163](0163-who-may-is-decided-before-the-transaction.md)

## Context

ADR 0163 has a constructor decide who may and read nothing, and the module's transactions count the ones they begin. A test over the count covers one implementation at a time. An application with a hundred implementations is held by the rule as written and by the sweep that moved its checks. One implementation written later that reads in its constructor, or opens a transaction there, is found by no test.

## Decision

- **`ImplementationChecks` (`framework-api-server`) makes every implementation a registry holds in the contexts the invoker makes for it.** A public action's is made with no user, as the invoker makes it whoever calls. Any other's is made with a user who holds no role, and with a user who holds every role of the application; never with no user, since the invoker refuses that call before it makes the implementation. The user with every role goes past each check to the end of the constructor, so a read after `requireRole` is reached too. The application gives its roles, since the framework does not know them. Each time it may refuse (an `ApiException`) or be made. It must not touch the database, and it must not fail otherwise, by an exception or an error (an `OutOfMemoryError` alone goes through: it is the JVM's). `madeWithTheDatabase(registry, everyRole, databaseUses)` names each one that does, with the context; `assertMadeWithoutTheDatabase` fails with them.
- **The registry must have started** (`requireExactly`): one that has not may hold fewer implementations than the application declares, and the guard refuses it (`IllegalStateException`) instead of checking part of them.
- **`databaseUses` is the application's count of what reaches the database:** the transactions begun (`TransactionServiceImpl.transactionsBegun()`) and the connections statements asked for (`TransactionAwareConnectionProvider.connectionsAcquired()`, `framework-jooq`). A read outside a transaction asks for a connection, so it is counted too.
- **The Store runs it over all its actions** with all its roles (`Role.names(EnumSet.allOf(Role.class))`; `NoTransactionForARefusalTest.noImplementation_touchesTheDatabase_whenItIsMade`).

## Consequences

- One test holds the rule for every implementation of an application, the ones written later included.
- A constructor that needs more than its context to be made (a value only the database has) is refused by the guard; it belongs in `run`.
