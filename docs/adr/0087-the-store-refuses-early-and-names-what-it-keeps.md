# 0087. The Store refuses early, and names what it keeps

- **Date:** 2026-12-24
- **Status:** Accepted

## Context

A review of 2026-12-24 of the Store found:

- **A blank login went to the server**, came back `api.INVALID_INPUT` and was shown as a connection error.
- **A sign-in undone after the Home failed to open** could fail in its turn: the code of the failure never showed, and the second exception left in place of the first.
- **On PostgreSQL, the start looked for the tables in every schema** of the database: one that held the Store's tables in another schema made the start skip creating them in its own.
- **A read of a user without a projection brought the password's verifier**, which only the sign-in needs.
- **The login's key was trimmed with `String.trim`**, which leaves the no-break space: `jdoe ` was a user other than `jdoe`.
- **Which tables a reset empties was a list of statements**, and nothing said what to do with a table added later.
- **The subquery of a user's items read `EN_PURCHASE` under its own name**, the name the query around may already give it.
- **The jOOQ classes held `Routines` and `ToBase64`**: the H2 function the dialect registers, generated as if it were the schema's, and used by nothing.
- **Deleting a product dropped every image of the cache**, where only its own had gone.
- Smaller things: the keys' tree in the comment of `RootKeys` left the login's branch out; the refusal of a line of no unit said `amount: at least 1`; a page past the end was found by an empty list rather than by the count.

## Decision

- **A blank login, the no-break space included, is refused before the call**, as a user not recognized (code 1).
- **A failure of undoing the sign-in is kept in the failure that caused it** (`addSuppressed`), and the login shows code 8.
- **On PostgreSQL, the start counts only the tables of the connection's current schema.**
- **`UserRepository.newProjection` leaves the password out.** An update without a projection still writes a password it carries: it means to.
- **The login's key is trimmed of every white space, the no-break spaces included**, then lower-cased. A database that holds a login whose key had a no-break space keeps it until the login is written again.
- **`DBReset.CLEARED_TABLES` lists the tables a reset empties, in order, and `DBReset.KEPT_TABLES` those it keeps** (the migration log). Every table of the schema is in one of the two.
- **The user subquery names its table** (`pu_of_user`).
- **The generator leaves routines out** (`includeRoutines=false`); the two classes are gone.
- **Deleting a product drops its own image only**: the delete answers the ids it took (`RETURNING`), and each is dropped once the transaction commits.
- The comment of `RootKeys` gives both branches; a line of no unit is refused as `the item quantity must be greater than zero`; a page past the end is the one the count says is the last.

## Consequences

- `DatabaseResetTablesTest` fails for a table in neither list or in both.
- `LoginUniquenessTest`, `AbstractUserRepositoryTest`, `AbstractProductRepositoryTest`, `AbstractPurchaseItemRepositoryTest`, `AbstractPurchaseRepositoryTest` (more than 1000 purchases deleted at once) and `HomePurchasesPanelTest` (what each row shows) cover the rest.
