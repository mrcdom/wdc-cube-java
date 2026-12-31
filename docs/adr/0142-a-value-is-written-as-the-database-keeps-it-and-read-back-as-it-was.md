# 0142. A value is written as the database keeps it, and read back as it was

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0129](0129-the-folding-of-text-is-one-rule-for-the-database-the-actions-and-the-presentations.md) and [0133](0133-an-update-sets-the-columns-whose-fields-changed.md); amended by [0145](0145-a-moment-is-cut-at-what-its-column-keeps.md); amended by [0157](0157-bytes-bound-as-bytes-a-moment-as-its-column-declares-and-only-the-tested-databases.md)

## Context

Some values went into the database as something else, or came back as something else:

- jOOQ binds a `LocalDateTime` as a `java.sql.Timestamp` and a `LocalDate` as a `java.sql.Date`, through the JVM's default zone and calendar. A wall-clock time in that zone's daylight-saving gap (`2026-03-29T02:30` in Berlin) is written, and compared, as an hour later; a day before 1582 is counted in the Julian calendar (`0001-01-01` comes back as `0000-12-29`). It reaches every repository's write and the expiries of the sessions, the nonces and the failed sign-ins.
- The database rounds a moment or a time below the microsecond: `9999-12-31T23:59:59.9999999` becomes the year 10000, which no reader of the row parses back, and `23:59:59.9999999` (`LocalTime.MAX`, an end of day) becomes `24:00:00`.
- A word of 512 characters or more was left out of the words only by PostgreSQL's functions, so `matchingWords` asked for less there than on H2 and in the presentations.
- An aggregate over a key with parameters changed the settings the `DSLContext` shares (`withStatementType` changes the object it is called on): every later statement of the application was written with its values in.
- `ChangedColumns.put(column, null)` did not compile: a value and an expression were the same name.

## Decision

- **A day and a wall-clock time are bound as they are** (`Zoneless`, `framework-jooq`): `DATE` and `TIMESTAMP` bound with `setObject` and read with `getObject` of the `java.time` class, which take no zone. `GenerateJooqSchema` gives every such column these types, and the session tables of `framework-auth` use them, so an insert, an update, a criterion and a condition written by hand over a generated column all bind them as they are; `CriterionTranslator` and an aggregate take a column made another way through `Zoneless.of`. A value with no column binds as it is when made with `Zoneless.value`. The migration log writes its time as a text the database reads.
- **A moment and a time are cut at the microsecond, never rounded**, before the statement is written (`DataGuardListener`), and **a day or a moment outside the years 1 to 9999 is refused** (`InvalidRequestException`).
- **A word has at most `Words.MAX_WORD - 1` characters everywhere** (`MAX_WORD` = 512, in `framework-commons`): a longer run is no word, for `Words.split`, the database's functions and the index alike. A text with words, all of them too long, still asks: it finds nothing, on every database (`Words.hasWord`).
- **An aggregate writes its values in on a copy of the settings.**
- **An aggregate refuses a name of its own steps** (`agg_g`, `agg_n`, `agg_r`) **and two names that differ only in case**, which a database folds into one column.
- **`ChangedColumns.putExpression(column, field)`** sets an expression; `put(column, value)` is a value, `null` included. A conversion of `set` and `setIf` still gets the `null`: it may give the column's own value for none (`v -> Boolean.TRUE.equals(v)` for a required flag).

## Consequences

- What a repository writes is what it reads back, in any JVM zone; a test that writes `2026-03-29T02:30` passes with `-Duser.timezone=Europe/Berlin`.
- An application that generates its jOOQ classes again gets the new types; one that writes its own fields of a day or a wall-clock time uses `Zoneless.DAY` and `Zoneless.WALL_CLOCK`.
- The functions of PostgreSQL are written once, by the JVM that runs the migration, and the indexes keep what they gave: a later rule, or a JVM with other Unicode tables, folds some text in another way. The remedy is a new step of the migrations that writes them again (`FoldedText.functionsDdl()`) and rebuilds the indexes (`REINDEX`).
- Past `DistinctValues.CANDIDATES` values matching a text, each database picks its candidates in its own order, so two may answer different values.

## Alternatives considered

- **Bind as it is only in the framework's own paths** (the criteria and the aggregates), and ask for a JVM in UTC: a repository's write and an expiry in a zone with daylight saving would still move an hour, and a day before 1582 would still come back another.
- **Round, as the database does**: an end of day would become the next midnight, and the last moment of the year 9999 a year no reader parses.
- **A conversion that never gets `null`**: the required columns a conversion fills for none would be written empty.
