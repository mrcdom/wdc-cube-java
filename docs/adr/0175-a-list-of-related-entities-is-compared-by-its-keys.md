# 0175. A list of related entities is compared by its keys

- **Date:** 2027-01-02
- **Status:** Accepted; adds to [0151](0151-a-related-key-and-a-code-in-one-line.md)

## Context

A repository that writes a relation in a table of its own (a user's units) asks `ChangedColumns.changed(getter)` whether to write its rows again. An entity has no `equals`, so a getter that gives the list itself (`User::units`) answers "changed" every time: the update deletes and inserts again rows nobody touched. The data stays right, so nothing shows it. `keyOf` covers one related entity; for a list, each repository wrote its own helper.

## Decision

**`Columns.keysOf(relation, key)`** is a getter of the keys of a list of related entities, in the list's order, or `null` when the list is:

```java
if (columns.changed(keysOf(User::units, Unit::id))) { ... }
if (columns.changed(keysOf(Visit::services, keyOf(VisitService::service, Service::id)))) { ... }
```

It is for an association, whose rows hold only the keys and their order. **A list the owner edits with itself** (an order's items) is compared by the values the update writes, through a function of the repository.

## Consequences

- The same entities in another order are a change, as their position may be written.
- What the related entities hold is not compared: it is not this update that writes it.
- Applied to a projection, it gives a list when the relation is marked, and `null` when it is not, so the projection still picks the relation.

## Alternatives considered

- **Entities equal by their key.** See [0174](0174-an-entity-declares-no-interface.md): an item edited in place would be lost.
