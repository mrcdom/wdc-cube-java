# WDC Framework — JOOQ

Declarative query builder over **JOOQ** with native JSON projection and support for multiple databases.

---

## Purpose

Enables SELECT queries with type-safe bean ↔ table mapping, where the result is serialized to **JSON directly by the database** and deserialized via streaming (Gson `JsonReader`). Supports partial projection (only the bean's non-null fields are included in the SELECT) and child collections via correlated subselects.

---

## Main Classes

| Class/Interface | Responsibility |
|-----------------|----------------|
| `JsonQueryBuilder<B, T>` | Fluent builder — registers fields, projections, ordering and 1:1 / 1:N relations |
| `JsonQuery<B, T>` | Immutable object produced by the builder — runs fetch, projection and parsing; `fetchAndCount` (a slice and its total in one statement, ADR 0111), `aggregate(AggregateSpec)`, `distinctValues`; `withAmbient(...)` gives the query's ambient |
| `JsonChildQueryBuilder<B, T>` | Builder for child collections (correlated subselects) |
| `JsonDialect` | Interface — generates native `JSON_OBJECT` / `JSON_ARRAY` per database |
| `JooqUtils` | Helper utilities for JOOQ |
| `QueryContext` | Execution context of a query (unique aliases + `DSLContext`, the query's ambient, `ctx.ambient(Xxx.class)`, and the joins on demand, `ctx.join(t, JOIN)`); the `DSLContext` is **injected** via `JsonQueryBuilder.setDSLContextSupplier` — the module has no global holder |
| `JsonFieldEntry` | (name, Field) pair for JSON projection |
| `JsonFieldType` | Enum of supported field types |
| `RelationKey` | Key of an associated entity mapped to this table's foreign-key column — an association projected by its key only needs no subselect, and a key whose columns are all NULL gives no bean, as the subselect would find none |
| `ChangedColumns<E>` | The columns of an update, each set only when its field changed (`Repository.changed`), and the UPDATE they make, which goes out only when one was set (ADR 0133) |
| `NewColumns<E>` | The columns of an insert: the fields the projection marks (none: every field) that have a value, the others left to their defaults, and the INSERT they make (ADR 0149) |
| `Columns` | `keyOf(relation, key)`, a getter of a related key (`null` when the relation is), `keysOf(relation, key)`, a getter of the keys of a list of related entities (ADR 0175), and `orNull(convert)`, a conversion that keeps the `null`, for both lists of columns (ADR 0151) |
| `JsonJoin` | A join a query takes only when a field reads it (`ctx.join(t, JOIN)`) |
| `AggregateSpec`, `Measure`, `AggregateRow` | A grouping with its measures, `QUERY.aggregate(spec)` |
| `FoldedText` | The migration that makes the database's `wdc_fold`/`wdc_words` (`FoldedText.migration(dsl)`), and the trigram and words indexes on PostgreSQL (`foldIndex`, `wordsIndex`; ADR 0129) |
| `DataGuardListener` | Refuses a value no column holds (a day outside the years 1 to 9999 included), cuts a moment or a time at the microsecond (a value written, at the digits its column declares: `ChangedColumns` and `NewColumns` do it, a statement written by hand calls `DataGuardListener.cut(value, column)`; a value compared stays whole), and turns SQLState 23 into `ConstraintViolationException` |
| `Zoneless` | A day and a wall-clock time bound and read as they are, with no zone (`DAY`, `WALL_CLOCK`, `value`, `of`, `typeOf`, which keep a column's digits): the types `GenerateJooqSchema` gives every `DATE` and `TIMESTAMP` column (ADR 0142, 0157) |
| `Binary` | Bytes bound with `setBytes` and read with `getBytes` (`BYTES`, `value`): the type `GenerateJooqSchema` gives every binary column, so no `Blob` is made on the connection (ADR 0157) |
| `CriterionTranslator` | Translates the domain's `Criterion` fields (`framework.domain.criteria`) into jOOQ `Condition`s |
| `TransactionAwareConnectionProvider` | jOOQ `ConnectionProvider` bound to `TransactionScope`: inside a transaction it hands out the scope's connection, outside it a standalone one |

---

## Supported Dialects

| Class | Database |
|-------|----------|
| `PostgresJsonDialect` | PostgreSQL |
| `H2JsonDialect` | H2 |

`JsonDialect.of` refuses any other database (`UnsupportedOperationException`): the framework's tests run on these two only.

---

## Usage Example

```java
public static final JsonQuery<User, EnUser> QUERY = new JsonQueryBuilder<User, EnUser>()
        .setAlias("u")
        .setBeanFactory(User::new)
        .setTableFactory(EN_USER::as)
        .setDSLContextSupplier(UserRepositoryImpl::dsl)
        .addI64("id", u -> u.id(), (u, v) -> u.withId(v), t -> t.ID)
        .addStr("userName", u -> u.userName(), (u, v) -> u.withUserName(v), t -> t.USERNAME)
        .addStr("name", u -> u.name(), (u, v) -> u.withName(v), t -> t.NAME)
        .build();

// Full projection
User prj = QUERY.newProjectionBean();
List<User> list = QUERY.fetchToList(prj, (t, q) -> q.where(t.USERNAME.startsWith("j")));
```

The field types take three letters each, so the mapping lines up: `addI32`, `addI64`, `addF64`, `addDec`, `addStr`, `addBit`, `addBin`, `addEnm`, `addDay` (`LocalDate`), `addLdt` (`LocalDateTime`), `addTim` (`LocalTime`), `addOdt`, `addUtc`; `RelationKey` takes the same names.

A repository's `update` writes only what changed through `ChangedColumns`: `ChangedColumns.of(dsl(), EN_X, newBean, oldBean, projection)`, then one call per column (`set(getter, column[, convert])`, `setIf(getter, accepts, column)`, `setAll(getter, value -> Map)`, `put(column, value)`, `putExpression(column, field)`), each answering whether it set its column, and `execute(where)`, which sends no UPDATE when none was set (ADR 0133). Its `insert(bean, projection)` writes through `NewColumns`: `NewColumns.of(dsl(), EN_X, bean, projection)`, then one call per column in a chain (`set(getter, column[, convert])`, `setAll(getter, value -> Map)`, `put(column, value)` and `putExpression(column, field)` for the key and the repository's own, `setNull(column)`), and `execute()`, or `insert()` for `returning(...)`/`onConflict(...)` (ADR 0149).

---

## Dependencies

| Artifact | Role |
|----------|------|
| `framework-commons` | Utilities |
| `framework-persistence` | `TransactionScope`, used by `TransactionAwareConnectionProvider` (brings `framework-domain`, whose `Criterion` `CriterionTranslator` reads) |
| `org.jooq:jooq` | Query DSL and execution |
| `framework-migration` | `Migration`/`Step`, which `FoldedText.migration` answers |
| `commons-text` | Text utilities |

---

## Maven Coordinates

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-jooq</artifactId>
    <version>2.0.0</version>
</dependency>
```
