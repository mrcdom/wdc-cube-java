# 0163. Who may is decided before the transaction

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0139](0139-every-implementation-is-made-for-each-call.md) and [0158](0158-the-store-decides-in-the-constructor-and-shows-the-clients-day.md); amended by [0164](0164-every-implementation-is-made-without-the-database-in-a-test.md)

## Context

ADR 0158 moved the Store's checks of who may into the constructors of its implementations, so a refusal no longer opened a transaction to roll it back. The rule was written as the Store's, but it is how every implementation of the framework's actions is written: an application that read 0139 alone would check the role in `run`, inside the transaction. Nothing showed that a refusal opens no transaction.

## Decision

- **An implementation decides who may in its constructor,** which the invoker runs before it opens the call's transaction (0139). An action for some roles starts it with `context.requireRole(Xxx.ROLES)`; one that acts for its user keeps `context.requireUser().userId()` in a final field made there. Both read only the context. A call with no user of an action that is not public never reaches a constructor: the invoker refuses it first (`api.SESSION_EXPIRED`), so `requireUser()` there gives the user the invoker already made sure of. The constructor reads nothing from the database. `ApiCall`'s javadoc and the actions guide state the rule.
- **The module's transactions count the ones they begin:** `TransactionServiceImpl.transactionsBegun()`. A block that joins the current transaction begins none, and one beside it (`requiresNew`) begins one more. A test reads the count before and after a call.
- **The Store shows it** (`NoTransactionForARefusalTest`): a price change by a user who holds none of its roles is refused in its constructor and begins no transaction; the same price change by an administrator begins one. A purchase with no user begins none either, refused by the invoker before its implementation is made. The count itself is shown on the module's transactions: nested blocks that join begin one, one beside them one more, and the blocks without a transaction none.

## Consequences

- A refused call costs no transaction in any application that follows the framework's rule, and a test shows it.
- An implementation that checks in `run` still refuses, but only after opening a transaction; a test over the count finds it.
