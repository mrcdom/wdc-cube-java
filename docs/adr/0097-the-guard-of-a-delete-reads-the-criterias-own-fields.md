# 0097. The guard of a delete reads the criteria's own fields

- **Date:** 2026-12-25
- **Status:** Accepted; amends [0095](0095-a-repository-refuses-only-a-delete-that-names-no-row.md)

## Context

Each repository gave `requireFilter` its own list of the criteria's fields, written by hand. A field added to a criteria and not to that list would be left out of the guard, and a delete by it alone would be refused as one without any criterion.

## Decision

- **`requireFilter(entity, criteria)` reads the fields from `criteria.criterions()`**, the list every criteria already gives its translation. A delete goes on when one of them is set (`isSet()`), whatever field it is.
- **Alternative groups alone still do not count**, and a field touched and then cleared filters nothing.

## Consequences

- A new field of a criteria counts for the guard from the start, with nothing else to change.
- `AbstractProductRepositoryTest.delete_withAFieldCleared_andOnlyAlternativeGroups_isRefused`.
