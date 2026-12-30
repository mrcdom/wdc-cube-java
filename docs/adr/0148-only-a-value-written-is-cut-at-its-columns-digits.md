# 0148. Only a value written is cut at its column's digits

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0145](0145-a-moment-is-cut-at-what-its-column-keeps.md); amended by [0149](0149-an-insert-writes-the-fields-it-carries.md)

## Context

`DataGuardListener` cut every moment and time a statement binds at the digits its type declares. That is right for a value written: a `TIMESTAMP(0)` would round `23:59:59.7` into the next day. It is wrong for a value compared. Over a `TIMESTAMP(0)` column, `AT >= 10:00:00.5` became `AT >= 10:00:00` and found the row of `10:00:00`, which comes before; `<`, `=`, `<>` and `IN` changed their answers too. The database compares the whole value correctly, and jOOQ does not tell a listener which part of the statement a value comes from.

## Decision

- **The guard cuts every value at the microsecond only**: the most a column keeps and a parameter carries, so a statement never has the database round a value into the next second, day or year.
- **What writes a value cuts it at its column's digits.** `ChangedColumns` cuts each value it sets, a `put` included. A statement written by hand cuts with `DataGuardListener.cut(value, column)`: `insertInto(EN_VISIT).set(EN_VISIT.AT, cut(at, EN_VISIT.AT))`.
- **A value compared is never cut at the column's digits**: a condition, a criterion and an aggregate compare the whole value.

## Consequences

- A condition answers what the database would answer for the value given.
- A repository that writes a moment by hand into a column of fewer than six digits calls `cut`; one that writes through `ChangedColumns`, or into a column of six digits (the default), has nothing to do.
