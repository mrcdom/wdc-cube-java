# 0157. Bytes bound as bytes, a moment as its column declares, and only the tested databases

- **Date:** 2026-12-31
- **Status:** Accepted; amends [0008](0008-read-only-and-read-write-repositories.md), [0142](0142-a-value-is-written-as-the-database-keeps-it-and-read-back-as-it-was.md) and [0149](0149-an-insert-writes-the-fields-it-carries.md)

## Context

- **jOOQ binds bytes on H2 as a `Blob`.** It makes the `Blob` on the statement's connection and binds it with `setBlob`; H2 keeps each one in the session until its `LOB_TIMEOUT`, 5 minutes by default. With a pool the connections stay open, so every image written stayed twice in memory meanwhile.
- **A generated type missed a column.** jOOQ reads a forced type's expression ignoring its spaces, so `TIMESTAMP WITHOUT TIME ZONE` matched no column.
- **A wall-clock time made by hand was cut to 6 digits, and written without its seconds.** `Zoneless.of` coerced a column to `TIMESTAMP(6)` whatever it declared, and its literal (`toString()`) left `:00` out.
- **A column made by hand bound through jOOQ in an update and an insert.** `ChangedColumns` and `NewColumns` handed the value to jOOQ, which binds a `LocalDateTime` through the JVM's zone, unless the column was a generated one.
- **A list of columns took an expression.** `setAll` let a `Field` through as an expression, beside the `putExpression` made for one.
- **Five dialects no test ran.** `JsonDialect.of` answered MySQL, SQLite, DuckDB, SQL Server and a generic fallback, besides H2 and PostgreSQL.
- **A collection's projection could change, and asked any slice.** `ProjectionList` and `ProjectionSet` were an `ArrayList` and a `HashSet` whose slice was set in place, and a limit above the row cap went down to the collection's query.
- **Nothing checked the generated jOOQ classes.** A change of the schema left them stale until someone ran the generator.
- **The migrations' runner took a connection and a context.** The context could hold another connection, and a step's record would not be in the step's transaction. The time of the record was written in as a text.
- **`fetch(criteria, n)`** read `n` as a limit, where a reader would expect an offset.
- **A words search with no usable word** (all longer than `Words.MAX_WORD`) went to the database to match nothing.

## Decision

- **Bytes are bound as bytes.** `Binary.BYTES` (`framework-jooq`) binds a `byte[]` with `setBytes` and reads it with `getBytes`; `GenerateJooqSchema` gives it to every binary column (`BINARY`, `VARBINARY`, `BINARY VARYING`, `LONGVARBINARY`, `BLOB`, `BINARY LARGE OBJECT`, `BYTEA`), and `Binary.value(bytes)` makes a value with no column. A space in a forced type's name is written `\s`.
- **A moment keeps its column's digits.** `Zoneless.typeOf(type)` is the type that binds a day or a wall-clock time with no zone, with the digits the type declares (6 when it declares none); `Zoneless.of(field)` coerces to it. A wall-clock literal always writes its seconds.
- **`ChangedColumns` and `NewColumns` bind every value as its column declares, with no zone**, whatever made the column.
- **A column takes a value wherever it is given one.** The one function that binds a value (`Zoneless.value`, under `set`, `setAll` and `put` of `ChangedColumns` and `NewColumns`) refuses a part of a query (`QueryPart`: a field, a `Select`, a `DSL.val`) with `IllegalArgumentException`: jOOQ would bind it as an object, the SQL of the expression as a text, or `NULL` in a column of numbers. An expression goes by `putExpression`.
- **Only H2 and PostgreSQL.** `JsonDialect.of` refuses any other database (`UnsupportedOperationException`); the dialects no test ran are gone.
- **A collection's projection does not change.** `ProjectionList` and `ProjectionSet` hold their one element; `withLimit` and `withOffset` answer a copy, and the slice may also be given to the constructor. A negative slice, or a limit above `RowCap.MAX_ROWS`, is refused (`InvalidRequestException`), and so is such a limit in the collection's query.
- **The jOOQ classes are checked.** `GenerateJooqSchema.assertFresh(config)` generates them into a folder of its own and names each class that differs, is missing or is left over; the Store's `JooqSchemaTest` calls it.
- **The migrations' runner takes the connection only**, `new MigrationRunner(connection[, log])`, and makes its context from it; the time of a step's record is bound as a value.
- **`fetch(criteria)` and `fetch(criteria, offset, limit)`**: the form with one number is gone.
- **A words search with no usable word is no row** (`DSL.falseCondition()`), without asking the database.
- **`RETURNING` on H2.** An insert with `returning` is safe on H2 only in a transaction that rolls back on the failure: H2 renders it as `SELECT … FROM FINAL TABLE (INSERT …)`, and a transaction that catches the failure and commits keeps the row.

## Consequences

- An image written holds no memory past its statement.
- A schema change fails the build until its classes are generated again.
- A repository reads `fetch(criteria, 0, n)` for the first `n` rows.
- An application on a database other than H2 and PostgreSQL brings its own `JsonDialect`, and the tests that prove it.
