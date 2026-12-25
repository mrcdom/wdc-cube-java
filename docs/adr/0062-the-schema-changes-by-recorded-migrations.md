# 0062. The schema changes by recorded migrations, each run once

- **Date:** 2026-12-22
- **Status:** Accepted; amends [0059](0059-a-session-holds-no-key-pair-and-the-backend-makes-its-jwt-secret.md) (where the key pair is dropped)

## Context

`DBCreate` made the tables a database lacked and then, at every start, looked at the schema to bring an older database up to date: whether `EN_USER` had its login key, how wide `EN_USER.PASSWORD` and the session's login were, whether `EN_PURCHASE` had its checkout id, whether `EN_PRODUCT.NAME` still ignored case on H2, and an index created "if not exists" for each foreign key. Each new change added another check, run on every start of every instance for as long as the code kept it, and none of them said whether a database had already been through it. A change that cannot be read off the schema — data converted, rows removed — had no way to be done once.

The sessions and the persistent sign-ins also named their user without referring to it: a row could outlive its user, and nothing in the database said it should not.

## Decision

**A table of the migrations run.** `EN_MIGRATION_LOG` (`ID` from `SQ_MIGRATION_LOG`, `SCRIPT_NAME`, `STEP_NAME`, `EXECUTED_AT` in UTC; a step once, `UK_MIGRATION_LOG_STEP`) records each step a database has run. A migration is a class of `store.scripts` implementing `Migration`, named `MigrationNNNNWhatItDoes`, with its steps in order; `DBCreate.migrations()` lists the migrations in the order they run, and `MigrationRunner` runs each step the log does not hold and records it. A start runs only what is new.

**A step and its record are one transaction**, and one runner takes a step at a time: a lock in the JVM, and on PostgreSQL a lock on the log until the step commits. A step that fails leaves no record and runs again on the next start; the second of two instances starting together finds the step recorded. On H2 a statement that changes the schema commits by itself, so there only what a step changes in the data is undone.

**`DBCreate` keeps the schema as it is now, and every migration runs on every database.** A table is created whole, with its keys and indexes; the migrations bring a database made before to the same result. A step finds out whether there is anything for it to do, so on a database `DBCreate` has just made each step changes nothing and is recorded; the log of every database then lists the same steps.

**The baseline.** A database made before the log has tables and no log. The log is made, and every migration runs on it, from `Migration0001Baseline`: the schema as it was when the log came in. That database may be of any earlier version, so the baseline's one step makes only what it lacks of that schema — the checks `DBCreate` ran at every start, now run once — and a database that already has it all is only recorded.

**The session's key pair goes by a migration.** `Migration0002SessionWithoutKeyPair` drops `EN_USER_SESSION.PUBLIC_KEY` and `PRIVATE_KEY` where they are ([ADR 0059](0059-a-session-holds-no-key-pair-and-the-backend-makes-its-jwt-secret.md): a session holds no key pair); the sessions stay.

**The sessions and the persistent sign-ins refer to their user.** `Migration0003UserForeignKeys` adds `FK_USER_SESSION_USER` and `FK_PERSISTENT_LOGIN_USER`, after removing the rows of users no longer there: nobody signs in by them. No action on delete: `UserRepositoryImpl.delete` ends the user's sessions first, as a change of the user does (the copies held in memory and the remote views signed in as the user, not only the rows), removes what is left of their rows and the persistent sign-ins, and then the user. The sign-in challenges and the failed sign-ins are kept by login, which may name no user, and refer to none.

## Consequences

- A start of a database already migrated reads the log and changes nothing; the checks of the schema run once per database.
- A change of the schema is its DDL in `DBCreate` and a migration at the end of the list; a migration once released is not changed, since databases have recorded it.
- The log is the scripts' own: the jOOQ classes leave it out, and `MigrationRunner` names it unquoted, so each database folds the name as it folds the DDL's. `DBReset` keeps it.
- A migration error stops the start, naming the migration and the step (`SQLException` with the cause); a clash of logins found by the baseline is such an error.
- A row of a session or a persistent sign-in for a user that does not exist is refused by the database. A user with purchases is still not deleted: the purchase refers to it.

## Alternatives considered

- **Record a new database's migrations without running them**, as done by being made: the steps would need no check of their own, but a database made before the log would then have to be told apart from a new one at each migration, and a table the old database lacked (made by `DBCreate` at the current schema) would meet a migration that adds what it already has.
- **Flyway or Liquibase**: the steps here are few and some convert data in Java (the password verifiers, the login keys), and the project keeps its dependencies to what it needs.
- **Delete in cascade from the user**: the rows would go with the user, but the copies of the sessions in memory and on the other instances would not, and a remote view signed in as the user would not be told.
