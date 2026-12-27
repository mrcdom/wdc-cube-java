# 0112. A mapping reads a day and a wall-clock time as they are

- **Date:** 2026-12-27
- **Status:** Accepted

## Context

A domain has plain days (a birth, a vaccine's next dose, a register's day) and wall-clock times with no zone (a sale, a note), `LocalDate` and `LocalDateTime` in Java, kept in `DATE` and `TIMESTAMP` columns. `JsonQueryBuilder` mapped no `DATE` column, and `addLdt`, whose name says a `LocalDateTime`, mapped a `TIMESTAMP` to an `OffsetDateTime`, read as UTC. A day read as an instant becomes midnight of some zone, and a day kept as a string gives up its type.

## Decision

1. `addDay` maps a `DATE` column to a `LocalDate`, `addLdt` a `TIMESTAMP` column to a `LocalDateTime`, and `addTim` a `TIME` column to a `LocalTime` (a unit's opening hours), each with the column as `t -> column` or `(t, ctx) -> column`. Their JSON is the ISO form (`2026-01-15`, `2026-01-15T09:30:00.000001`, `08:00:00`), read back exactly. Every type method has three letters (`I64`, `Str`, `Day`, `Ldt`, `Utc`…), so the fields of a mapping line up.
2. What `addLdt` did, an instant kept in a `TIMESTAMP` as UTC, is `addUtc`, with `toUtcLdt` to write it. A mapping that used `addLdt` with an `OffsetDateTime` stops compiling, instead of reading a different value.
3. `RelationKey.addDay` and `addTim` take a key that is a day or a time; `ProjectionValues.localDateTime` and `localTime` sit next to `localDate`.
4. The readers of a mapping agree: an aggregate groups by a day or a time and measures its `min`/`max` as a `LocalDate` or a `LocalTime` (`AggregateRow.get(name, LocalDate.class)`), `fetchAndCount` reads all three, and `distinctValues` lists the days of a `DATE` field and the times of a `TIME` field. It still refuses a timestamp, which has as many values as rows. A `ComparableCriterion<C, LocalDate>` compares with a `DATE` column, and a `ComparableCriterion<C, LocalTime>` with a `TIME` one, through `CriterionTranslator`, unchanged.

## Consequences

- The Store's purchase date, an instant, is `addUtc`.
- A day and a wall-clock time never pass through a zone between the database and the domain.

## Alternatives considered

- **Keep `addLdt` and add `addLocalDateTime`/`addLocalDate`:** nothing that exists changes, but `addLdt` keeps a name that promises a `LocalDateTime` and gives an `OffsetDateTime`, and the new names leave the pattern of the others.
