# 0150. An insert's conversion gets the null too

- **Date:** 2026-12-30
- **Status:** Accepted; amends [0149](0149-an-insert-writes-the-fields-it-carries.md); amended by [0151](0151-a-related-key-and-a-code-in-one-line.md) (`keyOf`, `orNull`)

## Context

In an update, a conversion gets the `null` too (ADR 0142): `columns.set(Pet::neutered, EN_PET.NEUTERED, v -> Boolean.TRUE.equals(v))` gives a required column its value for none. In an insert, `NewColumns` ran a conversion only on a value, and a field without one left its column out. The same line, copied from an update into an insert, compiled and left a `NOT NULL` column out, which failed the insert. A required translated text, written by `setAll`, fell in the same case.

## Decision

- **A conversion runs for each field the projection marks**, or for every field with no projection, and gets a `null` too, in `NewColumns` as in `ChangedColumns`. So does the function of `setAll`.
- **A `null` a conversion gives leaves the column out**, to its default. A `set` with no conversion is the identity, so it still writes only a value.
- **`marks(getter)`** tells whether the projection marks a field (a conversion of it runs); **`carries(getter)`** whether it goes in as it is (marked, and with a value).

## Consequences

- A line of a repository's update reads and works the same in its insert.
- A conversion an insert uses accepts a `null`, as an update's already does.
