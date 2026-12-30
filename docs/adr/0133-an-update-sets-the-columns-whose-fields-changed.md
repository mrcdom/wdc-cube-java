# 0133. An update sets the columns whose fields changed, in a list with no condition per column

- **Date:** 2026-12-29
- **Status:** Accepted; amended by [0142](0142-a-value-is-written-as-the-database-keeps-it-and-read-back-as-it-was.md) (`putExpression`; a conversion gets the `null` too) and [0149](0149-an-insert-writes-the-fields-it-carries.md) (`NewColumns`, its counterpart for an insert)

## Context

A repository's `update(newBean, oldBean, projection)` writes only what changed: a field the projection marks whose value differs from the old bean's, by `Repository.changed`'s rule. Each repository wrote that as a flat list with an `if` per column, a flag of its own (`hasChanges = true` in each) and a first `.set(ID, id)` only to open jOOQ's `UPDATE` step:

```java
var step = dsl.update(EN_PRODUCT).set(EN_PRODUCT.ID, newBean.id());
boolean hasChanges = false;
if (changed(newBean, oldBean, projection, p -> p.name())) {
    step.set(EN_PRODUCT.NAME, newBean.name());
    hasChanges = true;
}
// ... one per column
if (!hasChanges) {
    return false;
}
return step.where(EN_PRODUCT.ID.eq(newBean.id())).execute() > 0;
```

The list read linearly, but each `if` added to its complexity, and a flag forgotten in a new one sent the UPDATE without its column, or no UPDATE at all. The cases besides a column set to the getter's value: a value converted on the way (a price as a decimal, a description sanitized), a value derived from the entity (a related entity's id), one field written in several columns (a login and its key; a translated text), a condition besides the change (a required column never written empty), a rule that reads more than one field (an item's price, recomputed when the product or the price changes), and what the update does after it when a field changed (a cache dropped, the sessions ended, the rows the entity owns rewritten).

## Decision

`framework.jooq` has `ChangedColumns<E>`: the columns of one update, each set only when its field changed, and the UPDATE they make, which goes out only when one was set.

```java
var columns = ChangedColumns.of(dsl(), EN_PRODUCT, newBean, oldBean, projection);
columns.set(Product::name, EN_PRODUCT.NAME);
columns.set(Product::price, EN_PRODUCT.PRICE, BaseRepositoryImpl::decimal);
columns.set(Product::description, EN_PRODUCT.DESCRIPTION, ProductDescriptions::sanitized);
var imageChanged = columns.set(Product::image, EN_PRODUCT.IMAGE, ProductRepositoryImpl::imageOrNull);
var updated = columns.execute(EN_PRODUCT.ID.eq(newBean.id()));   // false, and no UPDATE, when none was set
```

- `set(getter, column)` and `set(getter, column, convert)`: the column, when the field changed. The getter may be any function of the entity, a derived value too; it is applied to the projection, the new bean and the old one alike. The conversion runs only for a column that is set, so a check it makes (`requireAtLeastOne`) checks what is written.
- `setIf(getter, accepts, column)` and its form with `convert`: the column, when the field changed and `accepts` takes its value (`Objects::nonNull` for a required column).
- `setAll(getter, value -> Map<Field<?>, ?>)`: the columns one field is written in (the login and its key; a text kept in one column per language).
- `put(column, value)` and `putExpression(column, expression)`: a column for a rule of its own, which reads more than one field.
- Each `set` answers whether it set its column; `changed(getter)` asks the same of a field no column holds (the rows the entity owns). What the update does after it reads those answers.
- `execute(where)` answers whether a row changed; with no column set it runs nothing and answers `false`. `isEmpty()` says whether one was set.

The columns are kept in a map and the UPDATE is made only at `execute`, so no first `.set(ID, id)` opens it. The rule stays `Repository.changed`'s, in `framework-domain`; `ChangedColumns` only applies it. The Store's four repositories are written with it, as the reference.

## Consequences

- A repository's update is the list of its columns, one call each: no `if` per column and no flag, and a column added to the list cannot be left out of the UPDATE.
- A rule that reads more than one field is still an `if`, around a `put`: it is the repository's own, and reads as one.
- Each `set` reads its field from the projection, the new bean and the old one, as `Repository.changed` did; a getter that derives a value derives it three times.

## Alternatives considered

- **A chain, each call answering the step** (`Changes.of(...).set(...).set(...)`): the list is shorter, but what the update does after it asks again which fields changed, and the name says little outside the update.
- **Keeping jOOQ's step** and wrapping only the flag: the first `.set(ID, id)` stays, and the step's types make a column of several values harder to add.
