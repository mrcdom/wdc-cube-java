# 0149. An insert writes the fields it carries

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0133](0133-an-update-sets-the-columns-whose-fields-changed.md) and [0148](0148-only-a-value-written-is-cut-at-its-columns-digits.md); amended by [0150](0150-an-inserts-conversion-gets-the-null-too.md) (a conversion gets the `null` too) and [0157](0157-bytes-bound-as-bytes-a-moment-as-its-column-declares-and-only-the-tested-databases.md) (`setAll` takes values; `RETURNING` on H2)

## Context

An update is a list of its columns through `ChangedColumns`. An insert had nothing of the kind: each repository wrote `if (x != null) step.set(...)` per column. Since ADR 0148, a moment an insert writes by hand is cut at its column's digits only if its author calls `DataGuardListener.cut(value, column)`. An insert could not be told which fields to write either: every field of the bean with a value went in, even one the caller had not asked for.

## Decision

- **`Repository.insert(bean, projection)`**: the projection says which fields go in, as an update's does. `insert(bean)` is `insert(bean, null)`, and no projection means every field with a value: the repository's default projection is a read one, which leaves the heavy fields out, and a field missing from it would be lost on create.
- **`NewColumns`** (`framework-jooq`) is the insert's list of columns, beside `ChangedColumns`: `NewColumns.of(dsl(), EN_X, bean, projection)`, then one call per column, in a chain.
  - `set(getter, column[, convert])` and `setAll(getter, value -> Map)` write a field when the projection marks it (or there is none) and the bean gives it a value. The getter is applied to the projection too, so a derived one works, and a conversion runs only then.
  - A field left out leaves its column to its default (`DEFAULT`, or `NULL` when it has none).
  - `put(column, value)` and `putExpression(column, field)` are the repository's own (the key, a value from outside the bean): the projection does not pick them, and a `null` in `put` leaves the column out. `setNull(column)` writes `NULL` into a column that has a default.
  - `carries(getter)` tells whether a field goes in.
  - Every value is cut at its column's digits, as `ChangedColumns` cuts its own.
  - `execute()` runs the INSERT; `insert()` hands the jOOQ step, for `returning(...)` and `onConflict(...)`. On H2 a `returning` is safe only in a transaction that rolls back on the failure: one that catches the failure and commits keeps the row (`FINAL TABLE`).
- **Inserts and updates stay in two classes**: an update reads the old state and answers what it set; an insert reads no old state and leaves a `null` to the default.

## Consequences

- A repository's insert is the list of its columns, with no `if` per column, and a moment it writes is cut without a call of its own.
- A caller can insert only some fields of a bean it holds, as it can update them.
- `DataGuardListener.cut(value, column)` stays for a write that goes through neither class.
