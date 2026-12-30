# 0145. A moment is cut at what its column keeps

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0142](0142-a-value-is-written-as-the-database-keeps-it-and-read-back-as-it-was.md); amended by [0148](0148-only-a-value-written-is-cut-at-its-columns-digits.md)

## Context

ADR 0142 cuts a moment or a time at the microsecond before the statement is written, so the database never rounds it. A column that keeps less is still rounded: `2026-12-30T23:59:59.7` written to a `TIMESTAMP(0)` column is kept as `2026-12-31T00:00:00`, another day, and an end of day (`LocalTime.MAX`) the next midnight. An application whose columns keep the second truncated every "now" by hand, and the write that forgot was wrong whenever a second rounded up.

## Decision

- **The guard cuts a bound moment or time at the fractional digits its data type declares**, never rounded: `TIMESTAMP(0)` at the second, `TIME(3)` at the millisecond. The type is the column's: a value written to a column or compared with one is bound with that column's type, which the generated tables declare (`SQLDataType.LOCALDATETIME(0)`).
- **A type that declares no digits is cut at the microsecond**, as before: a value with no column (`DSL.val(at)`), and `Zoneless.value`, whose type keeps six. A type that declares more than six is cut at six, what the databases keep at most.

## Consequences

- A repository writes `LocalDateTime.now(clock)` as it is, and reads back the same second; no write truncates by hand to stay on its day.
- A condition over the column cuts its value the same way, so it finds the row written with the same value.
- Truncating on purpose (a visit's time chosen in minutes) stays the application's.
