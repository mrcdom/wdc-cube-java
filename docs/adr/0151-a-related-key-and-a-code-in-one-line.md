# 0151. A related key and a code in one line

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0150](0150-an-inserts-conversion-gets-the-null-too.md)

## Context

Since ADR 0150, a conversion gets the `null` in both lists of columns (`ChangedColumns`, `NewColumns`), so every conversion that has nothing to say of it guards against it: `v -> v == null ? null : v.name()` for an enum's code. A related entity's key has to be taken in the getter, not in a conversion: an update compares the getter's values (`Repository.changed`, `Objects.deepEquals`), and an entity has no `equals`, so a getter that gives the related bean would mark its column changed every time. An entity that does not offer the key itself (`Purchase.userId()`) took a helper of the repository's, "the related bean's id, or `null`", one per relation.

## Decision

`Columns` (`framework-jooq`) gives the two in one line, for both lists of columns:

- **`keyOf(relation, key)`** is a getter of a related key: `key` of what `relation` gives, or `null` when it gives none. Applied to a projection, it gives the key of the nested projection when the relation is marked, and `null` when it is not, so the projection still picks the column.
- **`orNull(convert)`** is a conversion that keeps the `null`: `convert` of a value, and `null` for none.
- **A value for none stays a plain lambda** (`v -> Boolean.TRUE.equals(v)`).

```java
columns.set(keyOf(Pet::breed, Breed::id), EN_PET.BREED_ID);
columns.set(Pet::size, EN_PET.SIZE, orNull(Enum::name));
columns.set(Pet::neutered, EN_PET.NEUTERED, v -> Boolean.TRUE.equals(v));
```

An entity that offers the key for other uses (the criteria, the screens) keeps its getter: the Store writes `Purchase::userId`.

## Consequences

- A relation and a code are one line each, the same in an update and in an insert, with no helper of the repository's.
- A related key is compared by its value, so an update does not write a relation that did not change.
