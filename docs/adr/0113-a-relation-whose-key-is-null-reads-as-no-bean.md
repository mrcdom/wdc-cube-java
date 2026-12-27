# 0113. A relation whose key is NULL reads as no bean, by either path

- **Date:** 2026-12-27
- **Status:** Accepted

## Context

A relation declared with `addBeanField` and a key (`key -> key.addI64("id", t -> t.CUSTOMERID)`) is read in one of two ways. When the projection asks only for the key, the object is built from the row itself. When it asks for more, a subselect finds the associated row. With the foreign key column `NULL`, the subselect finds no row and leaves the field `null`, but the shortcut still built `{"id": null}`, and the reader made a bean whose every field was `null`. The same relation answered two ways, depending on the projection: a caller could not tell an anonymous sale with `sale.customer() == null`.

## Decision

The shortcut answers as the subselect: its JSON entry is `CASE WHEN` every column of the key `IS NULL` `THEN NULL ELSE` the object `END`. A key of several columns names no row only when all of them are `NULL`; with one of them set, the object is built, with the others `null`.

## Consequences

- A nullable relation (a sale's customer, a pet's father) reads as `null` when its key is `NULL`, whatever the projection.
- The condition is in the SQL, so the reader keeps reading any object it gets; an object of `null`s chosen by a subselect (a row whose columns are all `NULL`) is still read as such.

## Alternatives considered

- **The reader drops an object whose keys are all `null`:** no change in the SQL, but it would also drop an object a subselect read from a real row, and the reader would have to know which entries are keys.
